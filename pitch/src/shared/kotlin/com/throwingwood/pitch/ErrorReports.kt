package com.throwingwood.pitch

import com.throwingwood.engine.obj
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

// The app's own errors, sent through the feedback channel as the Apple apps do: `POST
// report` with `kind: "error"` (the web's backend/api/API.md "An error report from an
// app"). Each distinct error once a launch, at most 5 a launch and 20 a UTC day on the
// device, never retried, from a release device build alone (never a test run), and only
// while versions.json's `features.errorReports` is not false. Version 2 adds what leads to
// the cause (ErrorDetail.kt): the moment's `context`, the last `crumbs` and the `game` with
// every name a placeholder; over REPORT_BYTES the game goes first, then the crumbs, then the
// stack. Nothing of the player's goes: no name, member id, pitch code, device model, locale
// or anything typed (the OS's version only as `context.osVersion`).

/** Where in the app an error happened (the API's `mode`). */
enum class ErrorMode { HOME, PRACTICE, SOLO, WATCH, PITCH, OBSERVE, SETTINGS, OTHER;
    val label get() = name.lowercase()
}

/** One report's `r`: the API's fields for an app, and no others. */
class ErrorReport private constructor(val message: String, val stack: List<String>, val version: String?,
                                      val build: String?, val engine: String?, val mode: ErrorMode?,
                                      val detail: JSONObject? = null, val client: String = CLIENT,
                                      val os: String = client) {
    /** What makes two reports the same error: its source, message and first frame. */
    val key get() = listOf("error", message, stack.firstOrNull().orEmpty()).joinToString("\n")

    fun body(): JSONObject {
        val r = obj("kind" to "error", "source" to "error", "message" to message)
        if (stack.isNotEmpty()) r.put("stack", stack.joinToString("\n"))
        version?.let { r.put("version", it) }
        build?.let { r.put("build", it) }
        engine?.let { r.put("engine", it) }
        r.put("client", client)
        mode?.let { r.put("mode", it.label) }
        r.put("os", os)
        if (detail != null) {
            r.put("v", ErrorDetail.VERSION)
            for (k in listOf("context", "crumbs", "game")) detail.opt(k)?.let { r.put(k, it) }
        }
        // over the limit: the game goes first, then the crumbs, then the stack
        var body = obj("r" to r)
        for (k in listOf("game", "crumbs", "stack")) {
            if (body.toString().encodeToByteArray().size <= REPORT_BYTES) break
            r.remove(k)
            body = obj("r" to r)
        }
        return body
    }

    companion object {
        const val CLIENT = ApiNames.ANDROID_CLIENT
        const val MESSAGE_MAX = 300
        const val STACK_LINES = 60
        const val STACK_MAX = 8000
        /** A whole report, as UTF-8 JSON (the web's ERROR_LIMITS.bytes). */
        const val REPORT_BYTES = 200 * 1024
        private val VERSION = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
        private val BUILD = Regex("[0-9]{1,6}")

        /** The report, or null for a message that is blank once scrubbed. */
        fun make(message: String, stack: List<String>, version: String?, build: String?, engine: String?,
                 mode: ErrorMode?, detail: JSONObject? = null, client: String = CLIENT, os: String = client): ErrorReport? {
            val text = ErrorScrub.message(message).trim().let { it.take(it.offsetByCodePoints(0, minOf(MESSAGE_MAX, it.codePointCount(0, it.length)))) }
            if (text.isEmpty()) return null
            val frames = mutableListOf<String>()
            var chars = 0
            for (frame in stack.take(STACK_LINES)) {
                val f = ErrorScrub.message(frame).trim()
                val extra = f.length + if (frames.isEmpty()) 0 else 1
                if (f.isEmpty() || chars + extra > STACK_MAX) break
                chars += extra
                frames += f
            }
            return ErrorReport(text, frames, version?.takeIf(VERSION::matches), build?.takeIf(BUILD::matches),
                engine?.takeIf(VERSION::matches), mode, detail, client, os)
        }

        /**
         * `File.kt:412` frames of the app's own code, the throw's first, then the cause's:
         * never a class or method name (the file is enough, as the Apple apps' `#fileID`),
         * never a frame of the platform or a library.
         */
        fun frames(error: Throwable): List<String> {
            val out = mutableListOf<String>()
            var e: Throwable? = error
            val seen = mutableSetOf<Throwable>()
            while (e != null && seen.add(e) && out.size < STACK_LINES) {
                e.stackTrace.filter { it.className.startsWith("com.throwingwood.") && it.fileName != null && it.lineNumber > 0 }
                    .map { "${it.className.substringBeforeLast('.').removePrefix("com.throwingwood.")}/${it.fileName}:${it.lineNumber}" }
                    .distinct().forEach { if (out.size < STACK_LINES && it !in out) out += it }
                e = e.cause
            }
            return out
        }

        /**
         * The error's type and what it says: `EngineException: session.act: ...`. A JSON
         * error says only its type: its message quotes the data, which can hold a name.
         */
        fun describe(error: Throwable): String {
            val type = error.javaClass.simpleName.ifBlank { "Error" }
            if (error is org.json.JSONException) return type
            return type + (error.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
        }
    }
}

/**
 * The web's `scrubMessage` (src/net/errors.js) as the Apple apps carry it: every URL loses
 * its query and fragment, a pitch's `/p/<code>` or `/e/<code>` its code, a tag its letters,
 * and, outside an address, anything shaped like a pitch code; anywhere, a UUID and a home
 * directory's name. Control characters become spaces.
 */
object ErrorScrub {
    private val address = Regex("\\b(?:https?|blob|wss?)://[^\\s'\"()<>]+", RegexOption.IGNORE_CASE)
    private val tagPath = Regex("/(t|api/tag)/[a-z0-9]{8}\\b", RegexOption.IGNORE_CASE)
    private val tag = Regex("#[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}\\b", RegexOption.IGNORE_CASE)
    private val pitchPath = Regex("/(p|e)/[A-Za-z0-9]{4,40}")
    private val uuid = Regex("\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b", RegexOption.IGNORE_CASE)
    private val home = Regex("/(Users|home)/[^/\\s'\"()<>:]+")
    private val code = Regex("\\b(?=[2-9a-hjkmnp-z]*[2-9])(?=[2-9a-hjkmnp-z]*[a-hjkmnp-z])[2-9a-hjkmnp-z]{8,24}\\b")

    fun message(text: String): String {
        var s = buildString { text.forEach { append(if (it.code <= 0x08 || it.code in 0x0B..0x1F || it.code == 0x7F) ' ' else it) } }
        s = address.replace(s) { m -> m.value.substringBefore('?').substringBefore('#') }
        s = tagPath.replace(s) { "/${it.groupValues[1]}/-" }
        s = tag.replace(s, "#-")
        s = pitchPath.replace(s) { "/${it.groupValues[1]}/-" }
        s = uuid.replace(s, "-")
        s = home.replace(s) { "/${it.groupValues[1]}/-" }
        // a pitch code outside an address: 8 to 24 of its letters and digits, one of each
        val out = StringBuilder()
        var at = 0
        for (m in address.findAll(s)) {
            out.append(code.replace(s.substring(at, m.range.first), "-")).append(m.value)
            at = m.range.last + 1
        }
        return out.append(code.replace(s.substring(at), "-")).toString()
    }
}

/** The day's count, kept on the device by UTC day. */
interface ErrorTally {
    fun day(): String?
    fun count(): Int
    fun set(day: String, count: Int)
}

/**
 * Sends the app's errors, within the caps. One for the app; tests make their own with a
 * stubbed send, tally and clock.
 */
class ErrorReporter(
    private val allowed: Boolean,
    private val url: String,
    private val version: String?,
    private val build: String?,
    private val tally: ErrorTally,
    private val now: () -> Long = System::currentTimeMillis,
    /** The API's `client`: `android` or `steam`. */
    private val client: String = ErrorReport.CLIENT,
    /** The API's `os`: Android's is its client; a Steam build's the computer's ([steamOs]). */
    private val os: String = client,
    private val send: (String, JSONObject) -> Unit = { url, body -> plainPost(url, body, client) },
) {
    /** versions.json's `features.errorReports`, asked at each report. */
    @Volatile var isOn: () -> Boolean = { true }
    /**
     * Version 2's detail for a report made now: { context?, crumbs?, game? }
     * ([Crumbs.detail]). Null sends a version 1 report.
     */
    @Volatile var detail: (() -> JSONObject?)? = null
    private val sent = mutableSetOf<String>()
    private var launchCount = 0

    /** Reports a caught error, if it is worth one and the caps allow. True when sent. */
    fun report(error: Throwable, engine: String? = null, mode: ErrorMode? = null) =
        worth(error) && report(ErrorReport.describe(error), ErrorReport.frames(error), engine, mode)

    /**
     * Reports a message (a crash kept from the last run, for one), within the caps. A kept
     * crash passes the version and build it happened on, which an update may have changed,
     * and the detail kept at the crash ([kept]), not this run's.
     */
    @Synchronized fun report(message: String, stack: List<String>, engine: String? = null, mode: ErrorMode? = null,
                             version: String? = this.version, build: String? = this.build,
                             kept: JSONObject? = null): Boolean {
        if (!allowed || !runCatching { isOn() }.getOrDefault(false)) return false
        if (ErrorReport.make(message, stack, version, build, engine, mode, client = client, os = os)?.key.let { it == null || it in sent }) return false
        if (launchCount >= PER_LAUNCH) return false
        val detail = kept ?: detail?.let { runCatching { it() }.getOrNull() ?: JSONObject() }
        val r = ErrorReport.make(message, stack, version, build, engine, mode, detail, client, os) ?: return false
        val day = utcDay(now())
        val today = if (tally.day() == day) tally.count() else 0
        if (today >= PER_DAY) return false
        sent += r.key
        launchCount++
        tally.set(day, today + 1)
        // sent once: whatever the answer (429 too), never again
        send(url, r.body())
        return true
    }

    companion object {
        const val PER_LAUNCH = 5
        const val PER_DAY = 20

        /**
         * Whether an error is worth a report: not one the app expects and says in its own
         * words (a pitch's or the api's refusal, a network that is not there, a cancelled task).
         */
        fun worth(error: Throwable): Boolean = when (error) {
            is Refusal, is IOException, is kotlinx.coroutines.CancellationException -> false
            else -> true
        }

        fun utcDay(ms: Long): String = LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).toString()

        private val http by lazy {
            OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).cookieJar(CookieJar.NO_COOKIES)
                .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
        }

        /** The plain POST: no cookies, no credentials, fire and forget. */
        fun plainPost(url: String, body: JSONObject, client: String = ErrorReport.CLIENT) {
            val req = Request.Builder().url(url).header("User-Agent", "ThrowingWood ($client)")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {}
                override fun onResponse(call: Call, response: Response) { response.close() }
            })
        }
    }
}

