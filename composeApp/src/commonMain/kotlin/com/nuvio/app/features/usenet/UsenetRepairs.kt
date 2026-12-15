package com.nuvio.app.features.usenet

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** Where a PAR2 repair the engine runs for a release has got to, as GET /repairs/{key} reports it. */
data class UsenetRepairProgress(
    val stage: String,
    val done: Long,
    val total: Long,
    val queued: Boolean,
    val finished: Boolean,
    val ok: Boolean,
    /** What the stage is doing now, such as connecting, index, blocks or data; for diagnostics. */
    val step: String = "",
    /** Bytes the repair has downloaded so far. */
    val read: Long = 0,
    /** Article reads: fetched, lost everywhere, and failed attempts. */
    val articles: Long = 0,
    val missing: Long = 0,
    val errors: Long = 0,
    /** The kind of the last failed read: timeout, connection, provider or other. */
    val lastError: String = "",
    /** Why a finished repair failed, as the engine says it. */
    val error: String = "",
) {
    /** How far the current stage is, from 0 to 1, or null before it knows its size. */
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null

    /** One line for the in-app log; message ids in the engine's error are left out. */
    fun logLine(): String = buildString {
        append(if (queued) "queued" else "stage=$stage step=$step done=$done/$total")
        append(" read=$read articles=$articles missing=$missing errors=$errors")
        if (lastError.isNotEmpty()) append(" lastError=$lastError")
        if (finished) append(" finished ok=$ok")
        if (error.isNotEmpty()) append(" error=\"${error.replace(MESSAGE_ID, "<id>").take(200)}\"")
    }

    companion object {
        /** Waiting from the start, before the engine first answers. */
        val Waiting = UsenetRepairProgress("", 0, 0, queued = true, finished = false, ok = false)

        private val MESSAGE_ID = Regex("<[^>]*>")

        fun parse(text: String): UsenetRepairProgress? = runCatching {
            val json = Json.parseToJsonElement(text).jsonObject
            val progress = json["progress"] as? JsonObject
            fun JsonObject?.long(name: String) = (this?.get(name) as? JsonPrimitive)?.longOrNull ?: 0L
            fun JsonObject.bool(name: String) = (this[name] as? JsonPrimitive)?.booleanOrNull ?: false
            fun JsonObject?.text(name: String) = (this?.get(name) as? JsonPrimitive)?.content.orEmpty()
            UsenetRepairProgress(
                stage = (progress?.get("stage") as? JsonPrimitive)?.content.orEmpty(),
                done = progress.long("done"),
                total = progress.long("total"),
                queued = json.bool("queued"),
                finished = json.bool("finished"),
                ok = json.bool("ok"),
                step = progress.text("step"),
                read = progress.long("read"),
                articles = progress.long("articles"),
                missing = progress.long("missing"),
                errors = progress.long("errors"),
                lastError = progress.text("lastError"),
                error = json.text("error"),
            )
        }.getOrNull()
    }
}

internal object UsenetRepairs {
    /** The engine's X-Usenet-Failure for a read or open that waits for a PAR2 repair. */
    const val REPAIRING = "repairing"
}

/**
 * Runs [block] for at most [timeoutMs], except that time spent waiting for a PAR2 repair does not
 * count: a release whose missing articles are being rebuilt waits for them however long that takes,
 * then gets the whole allowance again. Returns null when it ran out of time.
 */
internal suspend fun <T : Any> withUsenetPreparationTimeout(timeoutMs: Long, block: suspend () -> T): T? = coroutineScope {
    val work = async { block() }
    fun waiting() = UsenetPlayback.repairProgress.value != null
    var result: T? = withTimeoutOrNull(timeoutMs) { work.await() }
    // Out of time while a repair is being waited for: its end starts the clock again.
    while (result == null && waiting()) {
        while (result == null && waiting()) {
            result = withTimeoutOrNull(1_000L) { work.await() }
        }
        if (result == null) result = withTimeoutOrNull(timeoutMs) { work.await() }
    }
    if (result == null) work.cancel()
    result
}
