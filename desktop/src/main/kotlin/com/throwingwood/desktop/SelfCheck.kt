package com.throwingwood.desktop

import com.throwingwood.engine.Engine
import com.throwingwood.engine.EngineCatalog
import com.throwingwood.engine.obj
import com.throwingwood.input.Gamepads
import org.json.JSONObject
import java.security.Security

/**
 * `--self-check`: what a packaged app image needs to start a game, with no window.
 * Loads `kubb` and plays the first golden match (m01) to its first throw, checking the
 * hashes against the vendored fixture (so musl's maths came along); loads `gamepads`,
 * which loads SDL3, and starts its gamepad subsystem; and finds SunEC, which TLS needs
 * and jdeps cannot see. Prints one line and returns the exit status.
 */
internal fun selfCheck(): Int = try {
    val golden = JSONObject(checkNotNull(object {}.javaClass.getResourceAsStream("/selfcheck.json")) {
        "selfcheck.json is missing"
    }.use { it.readBytes().decodeToString() })
    val version = Engine().use { engine ->
        // a corpus keeps its minor's version across hash-neutral patches (3.2.1's says 3.2.0)
        check(EngineCatalog.majorMinor(engine.version) == EngineCatalog.majorMinor(golden.getString("version"))) {
            "engine ${engine.version}, fixture ${golden.getString("version")}"
        }
        // golden.matches()[1] in the fixture's drive.lua.
        engine.call("new", obj("mode" to "match", "cpu" to "both", "seed" to 1001, "surface" to "grass",
            "wind" to "off", "first" to "A", "maxTurns" to 6,
            "start" to obj("year" to 2026, "month" to 11, "day" to 17, "hour" to 12, "min" to 0)))
        val start = engine.call("hash").getString("hash")
        check(start == golden.getString("start")) { "m01 starts at $start, not ${golden.getString("start")}" }
        var frames = 0
        while (engine.call("frame", obj("dt" to 1.0 / 60)).optJSONObject("action") == null)
            check(++frames < 20_000) { "m01: no action in 20000 frames" }
        val first = engine.call("hash").getString("hash")
        check(first == golden.getString("first")) { "m01's first throw is $first, not ${golden.getString("first")}" }
        engine.version
    }
    Gamepads().close()
    checkNotNull(Security.getProvider("SunEC")) { "no SunEC provider (jdk.crypto.ec): TLS would fail" }
    println("self-check ok: engine $version, m01 ${golden.getString("start")} ${golden.getString("first")}, " +
        "SDL3 gamepads, SunEC; libraries from ${System.getProperty("java.library.path")}")
    0
} catch (error: Throwable) {
    System.err.println("self-check failed: $error")
    1
}
