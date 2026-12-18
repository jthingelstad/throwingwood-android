package com.throwingwood.app

import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.pitch.Crumbs
import com.throwingwood.pitch.ErrorDetail
import com.throwingwood.pitch.ErrorReporter
import com.throwingwood.pitch.ErrorTally
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * An error report's game (ErrorDetail.placeholderGame, the web's API.md "An error report",
 * version 2) on the native Lua engine: the session's trail with every name a placeholder,
 * played again from its start through its actions, reaches the snapshot taken at the error,
 * as the web's `npm run errors:replay` checks it.
 */
class ErrorReportsTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    /** Plays the board's turns until `actions` have been taken or the match is over. */
    private fun Session.play(actions: Int) {
        for (i in 0..400) {
            if (kind == "over" || track.optJSONArray("log")?.length() ?: 0 >= actions) return
            when {
                isCpu || busy -> skipTurn()
                kind == "raise" -> act(obj("type" to "raise"))
                kind == "punish" -> act(obj("type" to "punish", "x" to cursor!!.num("x"), "y" to cursor!!.num("y")))
                ready -> {
                    val dial = state.child("dial")
                    val back = (dial.num("powerHi") + dial.num("powerLo")) / 2
                    val stop = (dial.num("releaseHi") + dial.num("releaseLo")) / 2
                    tap(10.0); tap(10.0 + back / 90); tap(10.0 + back / 90 + (back + stop) / 400)
                    skipTurn()
                }
                else -> fail(kind)
            }
        }
    }

    @Test fun aSoloMatchReplaysFromItsPlaceholdersToTheError() = Engine(app.assets).use { engine ->
        val s = Session(engine)
        val played = mutableListOf<String>()
        s.acted = { played += it }
        s.open(Session.Mode.BACKYARD, Backyard(togo = false, a = listOf("club"), b = listOf("beginner", "club"))
            .options("Gerda Fjord", 21))
        s.play(14)
        val trail = s.trail()!!
        val actions = trail.getJSONArray("actions")
        assertTrue(actions.length() >= 10)
        assertEquals(actions.length(), played.size)
        val game = ErrorDetail.placeholderGame(trail, engine = engine.version)!!
        assertNull(ErrorDetail.gameProblem(game))
        assertFalse(game.has("cut"))
        val text = game.toString()
        for (name in listOf("Gerda Fjord", "Club Bot", "Beginner Bot")) assertFalse(name, text.contains(name))
        assertEquals(actions.length(), game.getJSONArray("actions").length())
        Engine(app.assets).use { other ->
            other.call("restore", obj("snap" to game.getString("start")))
            val list = game.getJSONArray("actions")
            for (i in 0 until list.length()) {
                val r = other.call("apply", list.getJSONObject(i))
                assertTrue("action $i: $r", r.optBoolean("ok", true))
            }
            val reached = other.call("hash").str("hash")
            other.call("restore", obj("snap" to game.getString("now")))
            assertEquals("reaches the snapshot taken at the error", other.call("hash").str("hash"), reached)
            // and the placeholders stand in for the names in the hash too: it is not the named game's
            assertNotEquals(engine.call("hash").str("hash"), reached)
        }
    }

    /** Web #538: a player called Turn has the id `turn`, the engine's own word; what is sent still restores. */
    @Test fun aPlayerCalledTurnNeverBreaksTheSnapshot() = Engine(app.assets).use { engine ->
        val s = Session(engine)
        s.open(Session.Mode.BACKYARD, Backyard(togo = false).options("Turn", 21))
        s.play(6)
        val game = ErrorDetail.placeholderGame(s.trail(), engine = engine.version)!!
        assertNull(ErrorDetail.gameProblem(game))
        for (part in listOf(game.optString("now"), game.optString("start")).filter { it.isNotEmpty() })
            Engine(app.assets).use { fresh -> fresh.call("restore", obj("snap" to part)) }
    }

    @Test fun practiceReplaysFromItsOptionsAndSteps() = Engine(app.assets).use { engine ->
        val s = Session(engine)
        s.open(Session.Mode.PRACTICE, obj("scene" to "beach"))
        for (i in 0 until 3) {
            assertTrue(s.ready)
            val dial = s.state.child("dial")
            val back = (dial.num("powerHi") + dial.num("powerLo")) / 2
            val stop = (dial.num("releaseHi") + dial.num("releaseLo")) / 2
            s.tap(10.0); s.tap(10.0 + back / 90); s.tap(10.0 + back / 90 + (back + stop) / 400)
            s.skipTurn()
        }
        val detail = ErrorDetail.gameDetail(s.trail(), engine.version, s.phase, s.need)
        assertEquals("beach", detail.getJSONObject("context").getString("scene"))
        val game = detail.getJSONObject("game")
        assertNull(ErrorDetail.gameProblem(game))
        val ops = game.getJSONArray("ops")
        assertEquals(3, ops.length())
        Engine(app.assets).use { other ->
            other.call("new", JSONObject(game.getJSONObject("opts").toString()))
            for (i in 0 until ops.length()) assertTrue(other.call("apply", ops.getJSONObject(i)).optBoolean("ok", true))
            // practice has no snapshot or hash: the pieces stand where they stood
            val items = engine.call("view").optJSONArray("items")
            assertTrue(items != null && items.length() > 0)
            assertEquals(items.toString(), other.call("view").optJSONArray("items").toString())
        }
    }

    @Test fun anOnlineTrailStartsWhereTheMatchWasInstalled() = Engine(app.assets).use { engine ->
        val s = Session(engine)
        engine.call("new", Backyard(togo = false).options("Gerda Fjord", 5))
        s.open(Session.Mode.ONLINE, viewerSide = "A")
        val trail = s.trail()!!
        assertEquals("match", trail.getString("kind"))
        assertEquals(trail.getString("start"), trail.getString("now"))
        assertEquals(JSONArray().toString(), trail.getJSONArray("actions").toString())
        assertNull(ErrorDetail.gameProblem(ErrorDetail.placeholderGame(trail, engine = engine.version)))
    }

    /**
     * A whole report as the app sends it, from a solo match on the board: every part as the
     * api takes it and no name in it. Written to the log (tag ErrorReportExample) in pieces,
     * so it can be checked against the web's api and replayed there (docs/PORTING.md).
     */
    @Test fun aWholeReportFromASoloMatch() = Engine(app.assets).use { engine ->
        Crumbs.shared = Crumbs()
        ErrorMoment.start(app.applicationContext as android.app.Application)
        val s = Session(engine)
        s.acted = { Crumbs.add("play", it) }
        Crumbs.add("screen", "/home")
        Crumbs.add("tap", "play")
        s.open(Session.Mode.BACKYARD, Backyard(togo = false).options("Gerda Fjord", 33))
        Crumbs.add("screen", "/solo")
        Crumbs.add("count", "match_started_solo")
        s.play(9)
        val sent = mutableListOf<JSONObject>()
        val tally = object : ErrorTally {
            override fun day(): String? = null
            override fun count() = 0
            override fun set(day: String, count: Int) {}
        }
        val reports = ErrorReporter(true, "http://127.0.0.1:8798/api/report", "3.2.0", "1", tally) { _, body -> sent += body }
        reports.detail = {
            Crumbs.shared.detail(ErrorMoment.context(), ErrorDetail.gameDetail(s.trail(), engine.version, s.phase, s.need,
                mapOf("cpuSpeed" to s.speed, "throwLevel" to s.stroke.level), s.scene, s.computer))
        }
        assertTrue(reports.report(IllegalStateException("need.side is missing"), engine.version, com.throwingwood.pitch.ErrorMode.SOLO))
        val body = sent.single()
        body.toString().chunked(3000).forEachIndexed { i, part -> android.util.Log.i("ErrorReportExample", "%04d %s".format(i, part)) }
        val r = body.getJSONObject("r")
        assertEquals(2, r.getInt("v"))
        assertNull(ErrorDetail.contextProblem(r.getJSONObject("context")))
        assertNull(ErrorDetail.crumbsProblem(r.getJSONArray("crumbs")))
        assertNull(ErrorDetail.gameProblem(r.getJSONObject("game")))
        val context = r.getJSONObject("context")
        for (k in listOf("since", "hidden", "osVersion", "device", "viewport", "dpr", "heap", "pressure", "screen", "conn", "need", "turn", "level", "scene"))
            assertTrue(k, context.has(k))
        assertFalse(body.toString().contains("Gerda"))
        assertFalse(body.toString().contains(android.os.Build.MODEL))
        Crumbs.shared = Crumbs()
    }
}
