package com.throwingwood.pitch

import com.throwingwood.engine.Lua
import com.throwingwood.engine.LuaCatalog
import com.throwingwood.engine.NotCarried
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pitch's engines with stand-in engines (docs/ENGINES.md): which one each call goes
 * to, the settings an older pitch engine lacks, speaking down, and a match on an engine
 * this build does not carry. The real engines play two-engine pitches in the desktop
 * module's TwoEnginesTest; here the stand-ins can differ where a relabelled copy cannot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TwoEnginesPitchTest {
    /** A stand-in engine: its version, the pitch's engine it reports, its card's rows. */
    private class Stand(override val version: String, val rows: List<String>) : Lua {
        var room: String? = "3.2"
        val calls = mutableListOf<String>()
        override fun call(method: String, argument: JSONObject?): JSONObject {
            calls += method
            val value: Any? = when (method) {
                "pitch.announce" -> JSONObject().put("engine", (argument?.optString("engine")?.ifEmpty { null } ?: "3.3") + "+engines")
                    .put("engines", argument?.optJSONArray("carries"))
                "pitch.engineFor" -> JSONObject().put("engine", room ?: JSONObject.NULL).put("missing", JSONArray()).put("unknown", JSONArray())
                "pitch.sideOf" -> JSONObject.NULL
                "pitch.lobbyOf" -> JSONObject()
                "pitch.optionsOf" -> JSONObject().put("opening", "2-4-6").put("stacking", "on").put("tilt", "off")
                "pitch.constants" -> JSONObject().put("OPTION_DEFAULTS", JSONObject().put("opening", "2-4-6").put("stacking", "off").put("tilt", "off"))
                "pitch.optionRows" -> JSONObject().put("rows", JSONArray(rows.map { JSONArray().put(it).put(it.uppercase()).put(JSONArray()) }))
                else -> error("the stand-in has no $method")
            }
            return JSONObject().put("value", value)
        }
    }
    private val newest = Stand("3.3.0", listOf("scene", "set", "opening", "stacking", "tilt", "games"))
    private val older = Stand("3.2.0", listOf("scene", "opening"))
    private val catalog = object : LuaCatalog {
        override val carries = listOf("3.3", "3.2")
        override fun lua(minor: String): Lua = when (minor) { "3.3" -> newest; "3.2" -> older; else -> throw NotCarried(minor) }
    }

    private class Memory : Credentials {
        val map = mutableMapOf<String, String>()
        override fun read(key: String) = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }
    private class Socket(val out: MutableList<JSONObject>) : WebSocket {
        override fun request() = Request.Builder().url("http://127.0.0.1/ws").build()
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { out += JSONObject(text); return true }
        override fun send(bytes: ByteString) = false
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
    }
    private inner class Rig {
        val scheduler = TestCoroutineScheduler()
        val out = mutableListOf<JSONObject>()
        lateinit var socket: Pair<Socket, WebSocketListener>
        val pitch = Pitch(Transport(Endpoints.debug, Memory().also { it.put("pitch.cnfzmnpqrstu.player", "bob") }, "3.3.0"),
            catalog, CoroutineScope(StandardTestDispatcher(scheduler) + Job()), "cnfzmnpqrstu", false, "Lucky Larch", "standard", "", false)
        init {
            pitch.open = { _, listener -> Socket(out).also { s ->
                socket = s to listener
                listener.onOpen(s, Response.Builder().request(s.request()).protocol(Protocol.HTTP_1_1).code(101).message("").build())
            } }
            pitch.connect(); scheduler.runCurrent()
        }
        fun get(frame: String) { socket.second.onMessage(socket.first, frame); scheduler.runCurrent() }
    }
    private val members = """[{"id":"alice","role":"player","connected":true},{"id":"bob","role":"player","connected":true}]"""

    @Test fun theJoinAnnouncesEveryEngineAndTheLobbyRunsOnTheNewest() {
        val rig = Rig()
        val join = rig.out.first()
        assertEquals("join", join.getString("t"))
        assertEquals("3.3+engines", join.getJSONObject("me").getString("engine"))
        assertEquals(JSONArray(listOf("3.3", "3.2")).toString(), join.getJSONObject("me").getJSONArray("engines").toString())
        assertTrue("announce" in newest.calls.joinToString())
        assertTrue(older.calls.isEmpty())
    }

    @Test fun aPitchWhosePlayersShareTheOlderEngineSpeaksDownToIt() {
        val rig = Rig()
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        assertEquals("3.2", rig.pitch.nextEngine)
        val me = rig.out.last()
        assertEquals("me", me.getString("t"))
        assertEquals("3.2+engines", me.getJSONObject("me").getString("engine"))
        // said once: the same pitch again says nothing more
        val sent = rig.out.size
        rig.get("""{"t":"member","s":3,"host":"alice","member":{"id":"carol","role":"observer","connected":true}}""")
        assertEquals(sent, rig.out.size)
        // everyone carries the newest again: said again, once
        newest.room = "3.3"
        rig.get("""{"t":"left","s":4,"host":"alice","id":"carol"}""")
        assertEquals("3.3", rig.pitch.nextEngine)
        assertEquals("3.3+engines", rig.out.last().getJSONObject("me").getString("engine"))
    }

    /** The web's newerRows: the newest's rows the room's engine lacks (scene, set and games
     *  never), each on when the host set it off its default, with the web's words. */
    @Test fun aSettingTheRoomsEngineLacksIsShownWithItsNote() {
        val rig = Rig()
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        // a row LobbyWords names takes its word (the web's L.rows), another the engine's label
        assertEquals(listOf(NewerRow("stacking", "Kubb Stacking", true), NewerRow("tilt", "TILT", false)), rig.pitch.newerRows("day"))
        assertEquals("Needs every player on version 3.3.", rig.pitch.newerNote())
        assertEquals("Needs every player on version 3.3.", rig.pitch.unavailable("stacking", "day"))
        assertNull(rig.pitch.unavailable("opening", "day"))
        assertEquals("Kubb Stacking is off for this game: not every player has the newest Throwing Wood.", rig.pitch.newerOff("day"))
        // the newest for every player: nothing is missing
        newest.room = "3.3"
        rig.get("""{"t":"left","s":3,"host":"alice","id":"nobody"}""")
        assertEquals(emptyList<NewerRow>(), rig.pitch.newerRows("day"))
        assertNull(rig.pitch.newerOff("day"))
        // no engine shared: nothing to compare, START says why
        newest.room = null
        rig.get("""{"t":"left","s":4,"host":"alice","id":"nobody2"}""")
        assertNull(rig.pitch.nextEngine)
        assertEquals(emptyList<NewerRow>(), rig.pitch.newerRows("day"))
    }

    /** A watcher whose players share only an engine this build does not carry (Codex, #38):
     *  no rows to compare, and nothing thrown while the lobby draws. */
    @Test fun aRoomOnAnEngineThisBuildDoesNotCarryHasNoNewerRows() {
        val rig = Rig()
        newest.room = "9.9"
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        assertEquals("9.9", rig.pitch.nextEngine)
        assertEquals(emptyList<NewerRow>(), rig.pitch.newerRows("day"))
        assertNull(rig.pitch.newerOff("day"))
        assertNull(rig.pitch.unavailable("stacking", "day"))
    }

    @Test fun aMatchOnAnEngineThisBuildDoesNotCarryIsShownNeverPlayed() {
        val rig = Rig()
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get("""{"t":"start","m":"alice","v":1,"s":3,"n":1,"h":"h0","snap":"s0","meta":{"engine":"9.9"},"doc":{"started":true,"match":{"n":1,"engine":"9.9","players":{"A":[{"id":"alice"}],"B":[{"id":"bob"}]}}}}""")
        assertTrue(rig.pitch.oldMatch)
        assertNull(rig.pitch.matchEngine)
        assertEquals(EngineWords.OLD_MATCH, rig.pitch.status)
        assertNull("not out of step", rig.pitch.ended)
        assertTrue(rig.pitch.connected)
        assertFalse(rig.pitch.permission())
        // its actions are counted, never applied: neither engine is asked to play them
        rig.get("""{"t":"act","m":"alice","s":4,"id":"a1","n":1,"seq":1,"a":{"type":"throw"},"h":"h1"}""")
        assertEquals(1, rig.pitch.seq)
        assertTrue(listOf(newest, older).all { e -> e.calls.none { !it.startsWith("pitch.") } })
        // back to the lobby: the next match is this build's again
        rig.get("""{"t":"doc","s":5,"v":2,"doc":{"started":false,"match":null}}""")
        assertFalse(rig.pitch.oldMatch)
        assertEquals("", rig.pitch.status)
    }
}
