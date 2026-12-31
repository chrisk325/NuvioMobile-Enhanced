package com.nuvio.app.features.discord

import com.nuvio.app.core.deeplink.parseAppDeepLink
import com.nuvio.app.features.simkl.createSimklPkceMaterial
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.http.parseQueryString
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscordAuthTest {
    private val material = createSimklPkceMaterial(ByteArray(32) { 1 }, ByteArray(32) { 2 })
    private val callback = "discord-1588098478528270459:/authorize/callback"

    @Test
    fun `authorize url carries the pkce challenge and the registered redirect`() {
        val url = Url(buildDiscordAuthorizeUrl(material))
        assertEquals("1588098478528270459", url.parameters["client_id"])
        assertEquals(callback, url.parameters["redirect_uri"])
        assertEquals("openid sdk.social_layer_presence", url.parameters["scope"])
        assertEquals(material.challenge, url.parameters["code_challenge"])
        assertEquals("S256", url.parameters["code_challenge_method"])
        assertFalse(material.verifier in url.toString())
        assertTrue(discordAppAuthorizeUrl(url.toString()).startsWith("discord://action/oauth2/authorize?"))
    }

    @Test
    fun `parses the login callback`() {
        assertEquals(DiscordAuthCallback.Code("abc", "xyz"), parseDiscordAuthCallback("$callback?code=abc&state=xyz"))
        val denied = parseDiscordAuthCallback("$callback?error=access_denied&state=xyz") as DiscordAuthCallback.Error
        assertTrue(denied.isDenied)
        assertEquals("invalid_callback", (parseDiscordAuthCallback(callback) as DiscordAuthCallback.Error).error)
        assertNull(parseDiscordAuthCallback("nuvio://auth/trakt?code=abc&state=xyz"))
        assertNull(parseDiscordAuthCallback("discord-1588098478528270459:/other?code=abc"))
        assertNull(parseAppDeepLink("$callback?code=abc&state=xyz"))
    }

    @Test
    fun `pending logins expire`() {
        val pending = DiscordPendingLogin("v", "s", startedAtEpochMs = 1_000L)
        assertFalse(pending.isExpired(60_000L))
        assertTrue(pending.isExpired(60L * 60_000L))
        assertTrue(pending.isExpired(0L))
    }

    @Test
    fun `exchanges the code without a client secret`() = runTest {
        var form = ""
        val auth = auth { request ->
            form = request.body.toByteArray().decodeToString()
            respond("""{"token_type":"Bearer","access_token":"a","refresh_token":"r","expires_in":604800,"scope":"openid"}""")
        }
        assertEquals(DiscordCredentials("a", "r", 604_801_000L), auth.exchangeCode("code", material.verifier))
        val fields = parseQueryString(form)
        assertEquals("authorization_code", fields["grant_type"])
        assertEquals(material.verifier, fields["code_verifier"])
        assertEquals(callback, fields["redirect_uri"])
        assertNull(fields["client_secret"])
    }

    @Test
    fun `refresh keeps the old refresh token when discord sends no new one`() = runTest {
        val auth = auth { respond("""{"access_token":"b","expires_in":10}""") }
        assertEquals("r", auth.refresh(DiscordCredentials("a", "r", 0L)).refreshToken)
    }

    @Test
    fun `only an invalid grant ends the login`() = runTest {
        val revoked = auth { respond("""{"error":"invalid_grant"}""", HttpStatusCode.BadRequest) }
        assertTrue(assertFailsWith<DiscordAuthException> { revoked.refresh(DiscordCredentials("a", "r", 0L)) }.isGrantInvalid)

        val limited = auth { respond("{}", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "12")) }
        val error = assertFailsWith<DiscordAuthException> { limited.refresh(DiscordCredentials("a", "r", 0L)) }
        assertFalse(error.isGrantInvalid)
        assertEquals(12_000L, error.retryAfterMs)

        val broken = auth { respond("""{"access_token":"secret"""") }
        val message = assertFailsWith<DiscordAuthException> { broken.exchangeCode("c", "v") }.message.orEmpty()
        assertFalse("secret" in message)
    }

    @Test
    fun `gateway payloads leave out absent fields but keep a null heartbeat`() {
        val heartbeat = DiscordOutgoingPayload<JsonPrimitive>(op = DiscordOpCode.HEARTBEAT, d = JsonNull)
        assertEquals("""{"op":1,"d":null}""", discordGatewayJson.encodeToString(heartbeat))

        val identify = discordGatewayJson.encodeToString(
            DiscordOutgoingPayload(op = DiscordOpCode.IDENTIFY, d = DiscordIdentify(token = "Bearer a")),
        )
        val data = discordGatewayJson.parseToJsonElement(identify).jsonObject.getValue("d").jsonObject
        assertEquals("Bearer a", data.getValue("token").jsonPrimitive.content)
        assertEquals(setOf("token", "intents", "compress", "properties"), data.keys)

        val presence = discordGatewayJson.encodeToString(DiscordPresence(listOf(DiscordActivity(name = "Kuvio"))))
        assertFalse("null" in presence)
    }

    @Test
    fun `maps application image names to ids`() {
        assertEquals(
            mapOf("play" to "1", "pause" to "2"),
            parseDiscordAppAssets("""[{"id":"1","type":1,"name":"play"},{"id":"2","type":1,"name":"pause"},{"id":"3"}]"""),
        )
    }

    private fun auth(
        handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ) = DiscordAuth(HttpClient(MockEngine(handler)), nowEpochMs = { 1_000L })
}
