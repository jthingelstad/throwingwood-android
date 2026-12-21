package com.throwingwood.engine

import java.io.File

/** An engine's files from the jar's resources: `Engine` or `Engines/<mm>`. */
fun engineResources(root: String): EngineFiles = { path ->
    checkNotNull(Engine::class.java.getResourceAsStream("/$root/$path")) { "$root/$path" }.use { it.readBytes() }
}

val desktopVersion: String by lazy {
    checkNotNull(Engine::class.java.getResourceAsStream("/throwingwood-version.txt"))
        .bufferedReader().use { it.readText().trim() }.also { check(it.isNotBlank()) }
}

/** The newest engine alone, from the jar's resources. */
fun Engine() = Engine("desktop $desktopVersion", engineResources("Engine"))

/** Every engine the build carries: `Engine/`, and `Engines/<mm>/` for each one [Supported.older] names. */
fun EngineCatalog(client: String = "desktop $desktopVersion") =
    EngineCatalog(client, engineResources("Engine"), Supported.older.associateWith { engineResources("Engines/$it") })

/**
 * Two engines for the two-engine tests: the build's own when it carries an older one
 * ([Supported.older]), else the build's newest and a copy relabelled one minor below it
 * ([EngineCatalog.withOlderCopy]), in [dir]. With `TW_NEWER_ENGINE` set to the folder of a
 * newer engine (an untagged kubb-engine relabelled, the local check in docs/ENGINES.md), that
 * one is the newest and the build's newest the older: the layout a build has once it carries
 * the next minor.
 */
fun twoEngines(dir: File, client: String = "desktop test"): EngineCatalog {
    val newer = System.getenv("TW_NEWER_ENGINE")?.takeIf { it.isNotBlank() }
        ?: return EngineCatalog(client).let { if (Supported.older.isEmpty()) it.withOlderCopy(dir) else it }
    return EngineCatalog(client, EngineCatalog.directory(File(newer)), mapOf(Supported.NEWEST to engineResources("Engine")))
}
