package com.throwingwood.app

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.throwingwood.engine.obj
import com.throwingwood.pitch.ErrorMode
import com.throwingwood.pitch.ErrorReport
import com.throwingwood.pitch.ErrorReporter
import com.throwingwood.pitch.ErrorTally
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A crash is kept and reported at the next launch, as the Apple apps report MetricKit's
 * crashes: the handler writes the error's type, message and the app's own frames to a
 * private file, then lets Android end the process as it would have. The next run sends it
 * through the same caps as any other error, once versions.json has been asked.
 */
object Crashes {
    private const val FILE = "crash"
    @Volatile private var installed = false

    fun tally(context: Context) = object : ErrorTally {
        private val prefs = context.getSharedPreferences("errors", Context.MODE_PRIVATE)
        override fun day() = prefs.getString("day", null)
        override fun count() = prefs.getInt("count", 0)
        override fun set(day: String, count: Int) { prefs.edit().putString("day", day).putInt("count", count).apply() }
    }

    fun install(context: Context, mode: () -> ErrorMode) {
        if (installed) return
        installed = true
        val file = File(context.noBackupFilesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val frames = ErrorReport.frames(error)
                Log.e("ThrowingWood", "Crash ${error.javaClass.simpleName} " + frames.take(3).joinToString(" "))
                val kept = obj("message" to ErrorReport.describe(error), "stack" to JSONArray(frames),
                    "mode" to runCatching { mode().label }.getOrNull())
                val atomic = AtomicFile(file)
                val out = atomic.startWrite()
                try { out.write(kept.toString().encodeToByteArray()); atomic.finishWrite(out) }
                catch (e: Exception) { atomic.failWrite(out) }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Sends the last run's crash, if one was kept, and forgets it whether or not it went. */
    fun sendKept(context: Context, reports: ErrorReporter, engine: String) {
        val file = File(context.noBackupFilesDir, FILE)
        if (!file.isFile) return
        val kept = runCatching { JSONObject(AtomicFile(file).readFully().decodeToString()) }.getOrNull()
        AtomicFile(file).delete()
        if (kept == null) return
        val mode = ErrorMode.entries.find { it.label == kept.optString("mode") }
        val stack = kept.optJSONArray("stack")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        reports.report("Crash " + kept.optString("message"), stack, engine, mode)
    }
}
