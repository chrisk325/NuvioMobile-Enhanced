package com.nuvio.app.features.discord

import com.nuvio.app.features.simkl.SimklPkceMaterial
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import io.ktor.http.parseQueryString
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Clock

// Signs in with OAuth2 and PKCE, and uses the access token on the gateway as a bearer token, the way
// Metrolist does it (https://github.com/MetrolistGroup/Metrolist, GPL-3.0). The app only ever holds a
// token limited to DiscordRpcConfig.OAUTH_SCOPES, never the user's account token.

// Not in companion objects: a private one hides the serializer from the code that stores these classes.
private const val REFRESH_MARGIN_MS = 60L * 60L * 1_000L
private const val LOGIN_TIMEOUT_MS = 15L * 60L * 1_000L

@Serializable
internal data class DiscordCredentials(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String,
    @SerialName("expires_at_ms")
    val expiresAtEpochMs: Long,
) {
    val authorization: String
        get() = "Bearer $accessToken"

    fun needsRefresh(nowEpochMs: Long): Boolean = expiresAtEpochMs - nowEpochMs < REFRESH_MARGIN_MS
}

/** A login the user was sent to Discord for. Stored, because the app may be killed in the meantime. */
@Serializable
internal data class DiscordPendingLogin(
    @SerialName("verifier")
    val verifier: String,
    @SerialName("state")
    val state: String,
    @SerialName("started_at_ms")
    val startedAtEpochMs: Long,
) {
    fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs - startedAtEpochMs !in 0..LOGIN_TIMEOUT_MS
}

internal sealed interface DiscordAuthCallback {
    val state: String?

    data class Code(val code: String, override val state: String?) : DiscordAuthCallback

    data class Error(val error: String, override val state: String?) : DiscordAuthCallback {
        val isDenied: Boolean
            get() = error == "access_denied"
    }
}

/** Null when [url] is not the Discord login callback. */
internal fun parseDiscordAuthCallback(url: String): DiscordAuthCallback? {
    val prefix = "${DiscordRpcConfig.REDIRECT_SCHEME}:"
    if (!url.startsWith(prefix, ignoreCase = true)) return null
    val location = url.substring(prefix.length).substringBefore('#')
    if (location.substringBefore('?').trim('/') != "authorize/callback") return null
    val parameters = parseQueryString(location.substringAfter('?', ""))
    val state = parameters["state"]
    val code = parameters["code"]?.takeIf { it.isNotBlank() }
    return when {
        parameters["error"] != null -> DiscordAuthCallback.Error(parameters["error"].orEmpty(), state)
        code == null -> DiscordAuthCallback.Error("invalid_callback", state)
        else -> DiscordAuthCallback.Code(code, state)
    }
}

internal fun buildDiscordAuthorizeUrl(material: SimklPkceMaterial): String = buildString {
    append(DiscordRpcConfig.AUTHORIZE_URL)
    append("?client_id=").append(DiscordRpcConfig.APPLICATION_ID)
    append("&response_type=code")
    append("&redirect_uri=").append(DiscordRpcConfig.REDIRECT_URI.encodeURLParameter())
    append("&scope=").append(DiscordRpcConfig.OAUTH_SCOPES.encodeURLParameter())
    append("&state=").append(material.state.encodeURLParameter())
    append("&code_challenge_method=S256")
    append("&code_challenge=").append(material.challenge.encodeURLParameter())
}

/** The same page inside the Discord app, where the user is usually signed in already. */
internal fun discordAppAuthorizeUrl(authorizeUrl: String): String =
    authorizeUrl.replaceFirst("https://discord.com", "discord://action")

internal class DiscordAuthException(
    message: String,
    /** The grant is spent or revoked, so only a new login helps. */
    val isGrantInvalid: Boolean = false,
    val retryAfterMs: Long = 0L,
) : Exception(message)

internal class DiscordAuth(
    private val httpClient: HttpClient,
    private val nowEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun exchangeCode(code: String, verifier: String): DiscordCredentials =
        requestToken(
            grantType = "authorization_code",
            fields = mapOf(
                "code" to code,
                "redirect_uri" to DiscordRpcConfig.REDIRECT_URI,
                "code_verifier" to verifier,
            ),
        )

    suspend fun refresh(credentials: DiscordCredentials): DiscordCredentials =
        requestToken(
            grantType = "refresh_token",
            fields = mapOf("refresh_token" to credentials.refreshToken),
            previousRefreshToken = credentials.refreshToken,
        )

    private suspend fun requestToken(
        grantType: String,
        fields: Map<String, String>,
        previousRefreshToken: String? = null,
    ): DiscordCredentials {
        // Neither the request nor a failed parse may put its message in the log: both can hold tokens.
        val (status, retryAfter, body) = try {
            val response = httpClient.submitForm(
                url = DiscordRpcConfig.TOKEN_URL,
                formParameters = parameters {
                    append("client_id", DiscordRpcConfig.APPLICATION_ID)
                    append("grant_type", grantType)
                    fields.forEach { (name, value) -> append(name, value) }
                },
            ) {
                header(HttpHeaders.UserAgent, DiscordRpcConfig.userAgent)
            }
            Triple(response.status.value, response.headers[HttpHeaders.RetryAfter], response.bodyAsText())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw DiscordAuthException("Couldn't reach Discord")
        }

        if (status !in 200..299) {
            val error = runCatching {
                ((json.parseToJsonElement(body) as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull
            }.getOrNull()
            throw DiscordAuthException(
                message = "Discord login failed (HTTP $status${error?.let { ": $it" }.orEmpty()})",
                isGrantInvalid = error == "invalid_grant",
                retryAfterMs = if (status == 429) (retryAfter?.toDoubleOrNull() ?: 60.0).times(1_000).toLong() else 0L,
            )
        }

        val token = runCatching { json.decodeFromString<TokenResponse>(body) }.getOrNull()
        val refreshToken = token?.refreshToken?.takeIf { it.isNotBlank() } ?: previousRefreshToken
        if (token == null || token.accessToken.isBlank() || refreshToken == null) {
            throw DiscordAuthException("Discord sent an invalid login response")
        }
        return DiscordCredentials(
            accessToken = token.accessToken,
            refreshToken = refreshToken,
            expiresAtEpochMs = nowEpochMs() + token.expiresIn * 1_000L,
        )
    }

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token")
        val accessToken: String,
        @SerialName("refresh_token")
        val refreshToken: String? = null,
        @SerialName("expires_in")
        val expiresIn: Long,
    )
}
