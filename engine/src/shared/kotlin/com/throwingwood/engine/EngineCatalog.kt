package com.throwingwood.engine

import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.security.MessageDigest

/** An engine's files: a path under its folder (`engine.json`, `core/tw.lua`) to its bytes. */
typealias EngineFiles = (String) -> ByteArray

/** The engines a pitch can run on, by major.minor (`carries`, newest first): the
 *  [EngineCatalog], or a stand-in in the pitch's tests. */
interface LuaCatalog {
    val carries: List<String>
    /** The engine of major.minor [minor]; [NotCarried] for one this build does not carry. */
    fun lua(minor: String): Lua
}

/** One engine as a catalog of one: what a test's stand-in engine carries. */
class OneEngine(private val engine: Lua) : LuaCatalog {
    override val carries = listOfNotNull(EngineCatalog.majorMinor(engine.version))
    override fun lua(minor: String) = if (minor in carries) engine else throw NotCarried(minor)
}

/** A match, a save or a replay on an engine this build does not carry. */
class NotCarried(val minor: String?) : IllegalStateException("this build carries no engine ${minor ?: "(unnamed)"}")

/** The major.minor of an engine's version, as the engine's own `lobby.majorMinor` reads it. */
val Lua.minor get() = EngineCatalog.majorMinor(version)

/**
 * The engines this build carries (docs/ENGINES.md): the newest, which every new solo,
 * practice and local match plays on, and each older one in `older` (major.minor to its
 * files), which a pitch whose players carry nothing newer, a kept solo match and a replay
 * may still need. The app's is made from its assets (`Engine/` and `Engines/<mm>/` for each
 * major.minor in [Supported.older], written by scripts/vendor.py); a test makes its own
 * ([withOlderCopy]), so the app's list is never changed.
 *
 * Each engine is its own Lua state, made the first time it is asked for ([engine]) and
 * kept until [close]: an older one costs nothing until a match needs it. Reading the
 * catalog reads each engine.json and runs no Lua.
 */
class EngineCatalog(private val client: String, newest: EngineFiles,
                    older: Map<String, EngineFiles> = emptyMap()) : LuaCatalog, Closeable {
    private class Entry(val files: EngineFiles, val version: String)
    private val entries = LinkedHashMap<String, Entry>()
    private val made = HashMap<String, Engine>()
    private var closed = false
    /** The newest engine's major.minor. */
    val newest: String
    /** Every carried major.minor, newest first. */
    override val carries: List<String>
    /** Each carried engine's whole version, newest first, as its engine.json names it. */
    val versions: List<String>

    init {
        val top = manifestVersion(newest)
        this.newest = checkNotNull(majorMinor(top)) { "the newest engine names no version" }
        entries[this.newest] = Entry(newest, top)
        // an older folder is carried only under its own major.minor, below the newest
        val kept = older.mapNotNull { (mm, files) ->
            val version = runCatching { manifestVersion(files) }.getOrNull() ?: return@mapNotNull null
            if (majorMinor(version) != mm || compare(mm, this.newest) >= 0) null else mm to Entry(files, version)
        }.sortedWith { a, b -> compare(b.first, a.first) }
        for ((mm, entry) in kept) entries[mm] = entry
        carries = entries.keys.toList()
        versions = entries.values.map { it.version }
    }

    /** Whether this build carries the major.minor of [version] ("3.2", "3.2.0", "3.2+engines"). */
    fun has(version: String?) = majorMinor(version) in entries

    /** The whole version of the carried engine of major.minor [minor], or null. */
    fun version(minor: String?) = entries[majorMinor(minor)]?.version

    /** The engine of major.minor [minor] (the newest by default), made once. */
    @Synchronized fun engine(minor: String = newest): Engine {
        check(!closed) { "the engines are closed" }
        val mm = majorMinor(minor)
        made[mm]?.let { return it }
        val entry = entries[mm] ?: throw NotCarried(minor)
        return Engine(client, entry.files).also { made[mm!!] = it }
    }

    /** The engine for a match, save or replay that names [version]: its own when carried,
     *  [NotCarried] when not. A record that names none is the newest's (before engines). */
    fun engineFor(version: String?) = if (version.isNullOrEmpty()) engine() else engine(version)

    /** That engine if it has been made, else null: what a test reads to see it is lazy. */
    @Synchronized fun loaded(minor: String) = made[majorMinor(minor)]

    override fun lua(minor: String): Lua = engine(minor)

    /** A copy of this catalog's newest engine relabelled [version] (one minor below the
     *  newest by default: 3.2's is 3.1.9), written in [dir], carried beside the newest. The
     *  two play alike but name themselves apart: the second engine the two-engine tests
     *  need while a build carries one. */
    fun withOlderCopy(dir: File, version: String? = null): EngineCatalog {
        val (major, minor) = newest.split(".").map { it.toInt() }
        val label = version ?: if (minor > 0) "$major.${minor - 1}.9" else "${major - 1}.99.9"
        val mm = checkNotNull(majorMinor(label))
        val copy = relabel(entries.getValue(newest).files, File(dir, mm), label)
        return EngineCatalog(client, entries.getValue(newest).files, mapOf(mm to copy))
    }

    /** A catalog that carries only this one's engine of major.minor [minor], as a build that
     *  carries one engine does (a 3.2-only client, in the two-engine tests). */
    fun alone(minor: String) = EngineCatalog(client, (entries[majorMinor(minor)] ?: throw NotCarried(minor)).files)

    @Synchronized override fun close() {
        closed = true
        made.values.forEach { it.close() }
        made.clear()
    }

    companion object {
        /** "major.minor" of a version ("3.2.0", "3.2", "3.2+engines"), or null. */
        fun majorMinor(version: String?): String? {
            val m = Regex("^(\\d+)\\.(\\d+)").find(version ?: return null) ?: return null
            return "${m.groupValues[1].toInt()}.${m.groupValues[2].toInt()}"
        }

        /** Which of two major.minors is newer: below 0 when [a] is older ("3.9" before "3.10"). */
        fun compare(a: String, b: String): Int {
            val x = a.split(".").map { it.toInt() }
            val y = b.split(".").map { it.toInt() }
            return compareValuesBy(x, y, { it[0] }, { it[1] })
        }

        /** An engine's files in a folder on disk. */
        fun directory(dir: File): EngineFiles = { path -> File(dir, path).readBytes() }

        private fun manifestVersion(files: EngineFiles) =
            JSONObject(files("engine.json").decodeToString()).getString("version")

        /**
         * The engine in [from] written into [dir] as engine [version]: version.lua's VERSION
         * and engine.json's `version` rewritten, and version.lua's hash in engine.json with
         * them, every other file byte for byte. For tests and the local check of an untagged
         * engine only: a build never carries a relabelled engine.
         */
        fun relabel(from: EngineFiles, dir: File, version: String): EngineFiles {
            val manifest = JSONObject(from("engine.json").decodeToString())
            val files = manifest.getJSONObject("files")
            dir.deleteRecursively()
            for (path in files.keys()) File(dir, path).apply { parentFile.mkdirs() }.writeBytes(from(path))
            val lua = from("version.lua").decodeToString()
            val changed = lua.replace(Regex("local VERSION <const> = \"[^\"]+\""), "local VERSION <const> = \"$version\"")
            check(changed != lua) { "version.lua has no VERSION line" }
            File(dir, "version.lua").writeText(changed)
            files.put("version.lua", MessageDigest.getInstance("SHA-256").digest(changed.encodeToByteArray())
                .joinToString("") { "%02x".format(it) })
            File(dir, "engine.json").writeText(manifest.put("version", version).put("files", files).toString(2))
            return directory(dir)
        }
    }
}

/** Keep 3.x as the online default. Only explicit local development launches opt
 * into the staged minor. Older saves and replays resolve by their own version. */
fun developmentCatalog(client:String, files:(String)->EngineFiles):EngineCatalog {
    val older=mapOf(Supported.NEWEST to files("Engine")) +
        Supported.older.associateWith { files("Engines/$it") }
    return EngineCatalog(client,files("Engines/${Supported.DEVELOPMENT}"),older).also {
        check(it.carries==listOf(Supported.DEVELOPMENT,Supported.NEWEST)+Supported.older)
    }
}
