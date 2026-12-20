package com.throwingwood.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable

fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    pairs.forEach { (key, value) -> if (value != null) put(key, value) }
}
fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.items(key: String) = optJSONArray(key)?.objects().orEmpty()
fun JSONObject.str(key: String, default: String = "") = if (isNull(key)) default else optString(key, default)
fun JSONObject.child(key: String) = optJSONObject(key) ?: JSONObject()
fun JSONObject.num(key: String, default: Double = 0.0) = optDouble(key, default)

/** What the pitch layer asks of an engine: a stand-in plays it in the conformance tests. */
interface Lua {
    val version: String
    fun call(method: String, argument: JSONObject? = null): JSONObject
}

/** One Lua state per session. Only pass untrusted data through call/raw, never as code. */
class Engine internal constructor(client: String, read: (String) -> ByteArray) : Closeable, Lua {
    private var pointer = create().also { check(it != 0L) }
    override val version: String
    private external fun create(): Long
    private external fun module(handle: Long, key: ByteArray, code: ByteArray)
    private external fun invoke(handle: Long, method: ByteArray?, data: ByteArray): ByteArray
    private external fun destroy(handle: Long)

    init {
        try {
            val manifest = JSONObject(read("engine.json").decodeToString())
            for (path in manifest.getJSONObject("files").keys()) {
                module(pointer, path.removeSuffix(".lua").encodeToByteArray(), read(path))
            }
            trusted(BOOT)
            version = call("engineVersion").getString("version")
            check(version == manifest.getString("version"))
            call("useTune", obj("name" to "pointer"))
            call("setClient", obj("label" to client, "location" to "throwingwood.com"))
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    @Synchronized internal fun trusted(script: String): String {
        check(pointer != 0L)
        return invoke(pointer, null, script.encodeToByteArray()).decodeToString()
    }

    @Synchronized fun raw(method: String, argument: String = ""): String {
        check(pointer != 0L)
        val result = invoke(pointer, method.encodeToByteArray(), argument.encodeToByteArray()).decodeToString()
        if (result.startsWith("{\"error\":")) throw EngineException(method, JSONObject(result).getString("error"))
        return result
    }

    override fun call(method: String, argument: JSONObject?) = JSONObject(raw(method, argument?.toString() ?: ""))

    @Synchronized override fun close() {
        if (pointer != 0L) destroy(pointer)
        pointer = 0L
    }

    companion object {
        init { System.loadLibrary("kubb") }
        private const val BOOT = """
            local sources, loaded = __kubbSources, {}
            __kubbSources = nil
            function __kubbSource(name) return sources[name] end
            function import(name)
              name = name:gsub("%.lua$", "")
              if loaded[name] then return end
              loaded[name] = true
              return assert(load(assert(sources[name]), "@"..name, "t"))()
            end
            import "session/api"
            return "ready"
        """
    }
}

class EngineException(method: String, val reason: String) : IllegalStateException("$method: $reason")
