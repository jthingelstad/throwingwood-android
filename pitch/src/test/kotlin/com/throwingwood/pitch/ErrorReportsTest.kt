package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ErrorReportsTest {
    private class Memory : ErrorTally {
        var d: String? = null
        var n = 0
        override fun day() = d
        override fun count() = n
        override fun set(day: String, count: Int) { d = day; n = count }
    }

    private fun reporter(tally: ErrorTally = Memory(), allowed: Boolean = true, now: Long = 0L,
                         sent: MutableList<JSONObject> = mutableListOf()) =
        ErrorReporter(allowed, "http://127.0.0.1:8798/api/report", "3.2.0", "1", tally, { now }) { _, body -> sent += body }

    @Test fun scrubsAsTheWebDoes() {
        // the same cases as the web's scrubMessage and the Apple apps' ErrorScrub
        assertEquals("GET https://throwingwood.com/api/pitch failed",
            ErrorScrub.message("GET https://throwingwood.com/api/pitch?code=abc#x failed"))
        assertEquals("open https://play.throwingwood.com/p/-", ErrorScrub.message("open https://play.throwingwood.com/p/k7m2p9qx"))
        assertEquals("pitch - closed", ErrorScrub.message("pitch k7m2p9qxr3 closed"))
        assertEquals("tag #- and /t/-", ErrorScrub.message("tag #K7M2P9QX and /t/k7m2p9qx"))
        assertEquals("at /home/-/app and -", ErrorScrub.message("at /home/someone/app and 123e4567-e89b-12d3-a456-426614174000"))
        assertEquals("a b", ErrorScrub.message("a\u0007b"))
        // ordinary words are not pitch codes: no digit
        assertEquals("the pitch closed before the match began", ErrorScrub.message("the pitch closed before the match began"))
    }

    @Test fun carriesOnlyTheApisFields() {
        val sent = mutableListOf<JSONObject>()
        assertTrue(reporter(sent = sent).report("PitchError: lost k7m2p9qx2", listOf("app/Game.kt:12"), "3.2.0", ErrorMode.PITCH))
        val r = sent.single().getJSONObject("r")
        assertEquals(setOf("kind", "source", "message", "stack", "version", "build", "engine", "client", "mode", "os"), r.keys().asSequence().toSet())
        assertEquals("error", r.getString("kind"))
        assertEquals("PitchError: lost -", r.getString("message"))
        assertEquals("android", r.getString("client"))
        assertEquals("android", r.getString("os"))
        assertEquals("pitch", r.getString("mode"))
        assertEquals("1", r.getString("build"))
    }

    @Test fun clipsMessageAndStack() {
        val r = ErrorReport.make("x".repeat(400), List(30) { "app/F.kt:$it" + "y".repeat(200) }, "3.2.0-preview", "1234567", "3.2.0", null)!!
        assertEquals(300, r.message.length)
        assertTrue(r.stack.size <= 20)
        assertTrue(r.stack.joinToString("\n").length <= 3000)
        val body = r.body().getJSONObject("r")
        assertFalse(body.has("version"))
        assertFalse(body.has("build"))
        assertNull(ErrorReport.make("   ", emptyList(), null, null, null, null))
    }

    @Test fun keepsTheCaps() {
        val tally = Memory()
        val sent = mutableListOf<JSONObject>()
        val one = reporter(tally, sent = sent)
        assertTrue(one.report("A", emptyList()))
        assertFalse("the same error once a launch", one.report("A", emptyList()))
        for (i in 1..10) one.report("B$i", emptyList())
        assertEquals(ErrorReporter.PER_LAUNCH, sent.size)
        // later launches the same day stop at the day's cap
        repeat(5) { launch -> val r = reporter(tally, sent = sent); for (i in 1..5) r.report("L$launch-$i", emptyList()) }
        assertEquals(ErrorReporter.PER_DAY, sent.size)
        assertTrue("a new UTC day starts again", reporter(tally, now = 86_400_000L, sent = sent).report("next", emptyList()))
    }

    @Test fun sendsNothingWhenNotAllowedOrSwitchedOff() {
        val sent = mutableListOf<JSONObject>()
        assertFalse(reporter(allowed = false, sent = sent).report("A", emptyList()))
        val off = reporter(sent = sent).apply { isOn = { false } }
        assertFalse(off.report("A", emptyList()))
        assertTrue(sent.isEmpty())
    }

    @Test fun skipsExpectedErrors() {
        val sent = mutableListOf<JSONObject>()
        val r = reporter(sent = sent)
        assertFalse(r.report(IOException("offline")))
        assertFalse(r.report(Refusal(404, JSONObject())))
        assertTrue(r.report(IllegalStateException("Kubb engine execution failed: session/api:88: boom")))
        assertTrue(sent.single().getJSONObject("r").getString("stack").startsWith("pitch/ErrorReportsTest.kt:"))
    }

    @Test fun keptCrashKeepsItsOwnVersion() {
        val sent = mutableListOf<JSONObject>()
        assertTrue(reporter(sent = sent).report("Crash X", emptyList(), "3.1.1", null, "3.1.0", "7"))
        val r = sent.single().getJSONObject("r")
        assertEquals("3.1.0", r.getString("version"))
        assertEquals("7", r.getString("build"))
        assertEquals("3.1.1", r.getString("engine"))
    }

    @Test fun jsonErrorsSayOnlyTheirType() {
        assertEquals("JSONException", ErrorReport.describe(org.json.JSONException("Value Sneaky Name at 0")))
    }
}
