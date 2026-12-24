package com.throwingwood.pitch

import com.throwingwood.engine.Lua
import com.throwingwood.engine.objects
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * The pitch server's conformance fixtures (the web's backend/pitch-server/conformance,
 * vendored at the web commit `WEB` in scripts/vendor.py) replayed through [Pitch], with
 * no socket and no server: the rules are the fixtures' README, as the iPhone's
 * ConformanceTests read them.
 *
 * - The server's frames go in, in order; a `lost` one is not delivered, a `drop` or a
 *   `close` is the socket going as OkHttp reports it.
 * - Each frame this client sends must match the recorded one on the fields `check` lists.
 *   An `id` the client chose is its own, mapped to the recorded one from then on. What it
 *   sends after the last recorded frame is not judged: the recording ends there.
 * - `app` frames are this test standing in for the player (`act`, `set`, `me`). `client`
 *   and `game` frames must come from [Pitch] on its own: here the socket and the game
 *   layer above it (the web's sync.js, the iPhone's PitchController) are one class.
 * - The engine is a stand-in that takes every action and gives the hashes the fixture
 *   names: the moves are the engine's own tests', this is the wire alone.
 */
/** JSON values equal in structure (key order and number form aside). */
internal fun same(a: Any?, b: Any?): Boolean = when {
    (a==null || a==JSONObject.NULL) -> b==null || b==JSONObject.NULL
    a is JSONObject -> b is JSONObject && a.keys().asSequence().toSet()==b.keys().asSequence().toSet() &&
        a.keys().asSequence().all { same(a.opt(it),b.opt(it)) }
    a is JSONArray -> b is JSONArray && a.length()==b.length() && (0 until a.length()).all { same(a.opt(it),b.opt(it)) }
    a is Number -> b is Number && a.toDouble()==b.toDouble()
    else -> a==b
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConformanceTest {
    private val names=javaClass.getResource("/conformance")!!.let { java.io.File(it.toURI()) }
        .list()!!.filter { it.endsWith(".json") }.map { it.removeSuffix(".json") }.sorted()

    @Test fun everyScenarioReplays() {
        assertTrue(names.size>=15)
        val failures=mutableListOf<String>()
        for (name in names) {
            runCatching { replay(name) }.exceptionOrNull()?.let { failures+="$name: ${it.message}" }
        }
        assertTrue(failures.joinToString("\n"),failures.isEmpty())
    }

    /** A Pitch on a stand-in socket, for the cases the recordings do not hold. */
    private inner class Rig(hashes: List<Pair<JSONObject,String>>) {
        val scheduler=TestCoroutineScheduler()
        val engine=Stand(hashes)
        val out=mutableListOf<JSONObject>()
        val sockets=mutableListOf<Pair<Socket,WebSocketListener>>()
        val pitch=Pitch(Transport(Endpoints.debug,Memory().also { it.put("pitch.cnfzmnpqrstu.player","bob") },"3.2.0"),
            engine,CoroutineScope(StandardTestDispatcher(scheduler)+Job()),"cnfzmnpqrstu",false,"Lucky Larch","standard","",false)
        /** The clock the frames are stamped with, moved by the test. */
        var now=1_000_000L
        init {
            pitch.clock={ now }
            pitch.open={ _,listener -> Socket(out).also { socket ->
                sockets+=socket to listener
                listener.onOpen(socket,Response.Builder().request(socket.request()).protocol(Protocol.HTTP_1_1).code(101).message("").build())
            } }
            pitch.connect(); scheduler.runCurrent()
        }
        fun get(frame: String) { sockets.last().let { it.second.onMessage(it.first,frame) }; scheduler.runCurrent() }
        /** The line goes, before any wait for the next try. */
        fun cut() { sockets.last().let { it.first.gone=true; it.second.onFailure(it.first,IOException("dropped"),null) }; scheduler.runCurrent() }
        fun drop() { sockets.last().let { it.first.gone=true; it.second.onFailure(it.first,IOException("dropped"),null) }; scheduler.advanceTimeBy(1000); scheduler.runCurrent() }
    }
    private val members="""[{"id":"alice","role":"player","connected":true},{"id":"bob","role":"player","connected":true}]"""
    private val started="""{"t":"start","m":"alice","v":1,"s":3,"n":1,"h":"h0","snap":"s0","meta":{"engine":"3.2"},"doc":{"started":true,"match":{"players":{"A":[{"id":"alice"}],"B":[{"id":"bob"}]}}}}"""
    private fun a(x: Int)=JSONObject().put("k","throw").put("x",x)

    @Test fun aReturnToTheLobbyClearsTheMatch() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        assertEquals(1,rig.pitch.n)
        // the engine's backToLobby leaves `match` null: the lobby again, PLAY AGAIN answerable
        rig.get("""{"t":"doc","s":4,"v":2,"doc":{"started":false,"match":null}}""")
        assertEquals(0,rig.pitch.n)
    }

    @Test fun aJoinDuringAnUnfinishedRebuildAsksForTheWholeMatch() {
        val rig=Rig(emptyList())
        // joined mid-match: the log has not come when the socket drops
        rig.get("""{"t":"joined","s":4,"v":1,"host":"alice","members":$members,"doc":{"started":true,"match":{"n":1,"players":{"A":[{"id":"alice"}],"B":[{"id":"bob"}]}}},"match":{"n":1,"seq":0,"h":"h0","full":true,"log":{"of":1}}}""")
        rig.drop()
        val join=rig.out.last()
        assertEquals("join",join.getString("t"))
        assertTrue("no resume from a match never installed: $join",!join.has("n") && !join.has("seq"))
    }

    /** The kept throw to go is sent again after every join: an engine error there ends this
     *  match with its words, never the app. (The stand-in has no plain `apply`, so it throws.) */
    @Test fun anErrorWhileRevealingStopsThePitchNotTheApp() {
        val rig=Rig(listOf(a(1) to "h1"))
        val problems=mutableListOf<Throwable>()
        rig.pitch.problem={ problems+=it }
        rig.engine.need=JSONObject().put("kind","togo").put("round",1)
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.pitch.remember(JSONObject().put("type","togoReveal").put("side","B").put("round",1).put("salt","ab").put("baton","{}"))
        rig.get("""{"t":"act","m":"alice","n":1,"seq":1,"h":"h1","a":${a(1)}}""")
        rig.scheduler.advanceTimeBy(1000); rig.scheduler.runCurrent()
        assertEquals(listOf("the stand-in engine has no apply"),problems.map { it.message })
        assertTrue(rig.pitch.stopped)
        assertEquals("This match is out of step.",rig.pitch.status)
    }

    @Test fun aRefusedActionThenADropAsksForTheWholeMatch() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        val mine=rig.out.last().getString("id")
        rig.get("""{"t":"refused","id":"$mine","n":1,"seq":1,"why":"seq","head":{"n":1,"seq":1,"h":"x1"}}""")
        rig.drop()
        val join=rig.out.last()
        assertEquals("join",join.getString("t"))
        assertTrue("no resume against the refused action: $join",!join.has("n") && !join.has("seq"))
    }

    @Test fun missedActionsAreCheckedWithTheHostsOfTheMatch() {
        val rig=Rig(listOf(a(1) to "h1"))
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.drop()
        rig.get("""{"t":"joined","s":5,"v":1,"host":"bob","members":$members,"match":{"n":1,"seq":1,"h":"h1","full":false,"hosts":["alice","bob"],"acts":[""" +
            """{"t":"act","m":"alice","s":4,"id":"a1","n":1,"seq":1,"a":${a(1)},"h":"h1"}]}}""")
        assertEquals(1,rig.pitch.seq)
        assertEquals("[\"alice\",\"bob\"]",rig.engine.lastCtx?.optJSONArray("host").toString())
    }

    /** What the pitch answers the last join with, at [seq] (PROTOCOL.md 7): the actions after
     *  the join's `seq`, or the whole match for one ahead of the head or with none. */
    private fun answer(rig: Rig,s: Int,seq: Int,h: String,acts: List<String> = emptyList(),host: String="alice") {
        val join=rig.out.last { it.optString("t")=="join" }
        val at=join.optInt("seq",-1)
        val resumes=at in 0..seq
        rig.get("""{"t":"joined","s":$s,"v":1,"host":"$host","members":$members,"match":{"n":1,"seq":$seq,"h":"$h",""" +
            (if (resumes) """"full":false,"hosts":["alice"],"acts":[${acts.drop(at).joinToString(",")}]}}""" else """"full":true,"snap":"s$seq","log":1}}"""))
        if (!resumes) rig.get("""{"t":"log","n":1,"i":0,"of":1,"start":{"snap":"s0","h0":"h0","meta":{"engine":"3.2"},"hosts":["alice"]},"acts":[${acts.joinToString(",")}]}""")
    }

    /** The line drops while the throw is still being computed: it is kept, and goes on the
     *  reconnect, whether or not the join was out. The join does not count it: the pitch
     *  cannot have it, and would send the whole match for an action ahead of its head. */
    @Test fun aThrowReleasedAsTheConnectionDropsIsSentOnTheReconnect() {
        for (joining in listOf(false,true)) {
            val rig=Rig(emptyList())
            rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
            rig.get(started)
            if (joining) rig.drop() else rig.cut()
            assertTrue(!rig.pitch.canWrite)
            rig.engine.hash="h1"
            rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
            assertEquals("held for the reconnect",1,rig.pitch.outbox.size)
            val mine=rig.pitch.outbox.single()
            rig.scheduler.advanceTimeBy(1000); rig.scheduler.runCurrent()
            assertEquals("one join, on its own wait",2,rig.out.count { it.optString("t")=="join" })
            assertEquals(0,rig.out.last().getInt("seq"))
            answer(rig,5,0,"h0")
            assertSentAgain(rig,mine)
        }
    }

    /** The throw went out into a line already dead: the pitch has no such action, so it sends
     *  the whole match, and the throw is made again on it and goes again. */
    @Test fun aThrowLostOnItsWayIsSentAgainOnTheWholeMatch() {
        val rig=Rig(listOf(a(1) to "h1"))
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        val mine=rig.pitch.outbox.single()
        rig.drop()
        assertEquals("it may have arrived: the join counts it",1,rig.out.last().getInt("seq"))
        answer(rig,5,0,"h0")
        assertEquals("the board holds it","h1",rig.engine.hash)
        assertSentAgain(rig,mine)
    }

    private fun assertSentAgain(rig: Rig,mine: String) {
        val act=rig.out.last()
        assertEquals("act",act.getString("t"))
        assertEquals(mine,act.getString("id"))
        assertEquals(1,act.getInt("seq"))
        assertEquals("h1",act.getString("h"))
        rig.get("""{"t":"ok","re":"act","id":"$mine","n":1,"seq":1,"s":6}""")
        assertEquals(1,rig.pitch.seq)
        assertEquals(emptyList<String>(),rig.pitch.outbox)
        assertTrue(rig.pitch.canWrite)
        assertTrue(rig.out.none { it.optString("t")=="resync" })
        assertEquals(null,rig.pitch.ended)
    }

    /** The match went another way meanwhile and the throw no longer goes on from it: given
     *  up, and the board is the pitch's. */
    @Test fun aLostThrowThatNoLongerFitsIsGivenUp() {
        val rig=Rig(emptyList()) // the engine refuses it now
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        val sent=rig.out.count { it.optString("t")=="act" }
        rig.drop()
        answer(rig,5,0,"h0")
        assertEquals(sent,rig.out.count { it.optString("t")=="act" })
        assertEquals(emptyList<String>(),rig.pitch.outbox)
        assertEquals("h0",rig.engine.hash)
        assertTrue(rig.pitch.canWrite)
    }

    /** The host threw for this member meanwhile: the throw kept here lost its place, so the
     *  whole match is asked for and the kept throw goes with it. */
    @Test fun aKeptThrowThatLostItsPlaceAsksForTheWholePitch() {
        val rig=Rig(listOf(a(2) to "h1b"))
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.drop()
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        rig.get("""{"t":"joined","s":6,"v":1,"host":"alice","members":$members,"match":{"n":1,"seq":1,"h":"h1b","full":false,"hosts":["alice"],"acts":[""" +
            """{"t":"act","m":"alice","s":5,"id":"a1","n":1,"seq":1,"a":${a(2)},"h":"h1b"}]}}""")
        assertEquals("resync",rig.out.last().getString("t"))
        assertTrue("the kept throw is not sent",rig.out.none { it.optString("t")=="act" })
        assertEquals(null,rig.pitch.ended)
        rig.get("""{"t":"state","s":6,"v":1,"host":"alice","members":$members,"match":{"n":1,"seq":1,"h":"h1b","full":true,"log":{"of":1}}}""")
        assertEquals(emptyList<String>(),rig.pitch.outbox)
    }

    /** A throw computed as the pitch closed for good is not kept: a join after it asks for
     *  the whole match, which takes the board back. */
    @Test fun aThrowThatEndsAfterThePitchClosedAsksForTheWholeMatch() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.get("""{"t":"error","code":"replaced"}""")
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        assertEquals(emptyList<String>(),rig.pitch.outbox)
        rig.pitch.connect(); rig.scheduler.runCurrent()
        val join=rig.out.last()
        assertEquals("join",join.getString("t"))
        assertTrue("no resume with the board ahead: $join",!join.has("n") && !join.has("seq"))
    }

    @Test fun aJoinAfterTheAccountIsTakenInstallsTheMatchAgain() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.get("""{"t":"error","code":"replaced"}""")
        rig.pitch.connect(); rig.scheduler.runCurrent()
        val join=rig.out.last()
        assertEquals("join",join.getString("t"))
        assertTrue("a full join, so installed() brings the board back: $join",!join.has("n") && !join.has("seq"))
    }

    @Test fun aResumeOnAnotherBranchAsksForTheWholePitch() {
        // the host took seq 1 for this client while it was away; the board here has its own seq 1
        val rig=Rig(listOf(a(2) to "elsewhere"))
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        rig.drop()
        rig.get("""{"t":"joined","s":7,"v":1,"host":"alice","members":$members,"match":{"n":1,"seq":2,"h":"h2b","full":false,"hosts":["alice"],"acts":[""" +
            """{"t":"act","m":"alice","s":6,"id":"a2","n":1,"seq":2,"a":${a(2)},"h":"h2b"}]}}""")
        assertEquals("resync",rig.out.last().getString("t"))
        assertEquals(null,rig.pitch.ended)
        assertTrue(rig.pitch.connected)
    }

    @Test fun nothingIsWrittenWhileAResyncIsOut() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        assertTrue(rig.pitch.canWrite)
        rig.get("""{"t":"member","s":6,"host":"alice","member":{"id":"carol","role":"player","connected":true}}""")
        assertEquals("resync",rig.out.last().getString("t"))
        assertTrue(!rig.pitch.canWrite)
    }

    @Test fun anUnansweredActionCountsOnceOnAResume() {
        val rig=Rig(listOf(a(2) to "h2",a(3) to "h3"))
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.engine.hash="h1"
        rig.pitch.act(a(1),JSONObject().put("hash","h1").put("snap","s1"))
        val mine=rig.out.last().getString("id")
        rig.drop()
        val join=rig.out.last()
        assertEquals("join",join.getString("t"))
        assertEquals(1,join.getInt("seq"))
        // two actions missed behind this client's own, unanswered: both taken, no resync
        rig.get("""{"t":"joined","s":7,"v":1,"host":"alice","members":$members,"match":{"n":1,"seq":3,"h":"h3","full":false,"hosts":["alice"],"acts":[""" +
            """{"t":"act","m":"alice","s":5,"id":"a2","n":1,"seq":2,"a":${a(2)},"h":"h2"},{"t":"act","m":"alice","s":6,"id":"a3","n":1,"seq":3,"a":${a(3)},"h":"h3"}]}}""")
        assertTrue(rig.out.none { it.optString("t")=="resync" })
        assertEquals(3,rig.pitch.seq)
        assertEquals("act",rig.out.last().getString("t"))
        rig.get("""{"t":"ok","re":"act","id":"$mine","n":1,"seq":1,"s":4,"dup":true}""")
        assertEquals(3,rig.pitch.seq)
        assertEquals(emptyList<String>(),rig.pitch.outbox)
    }

    private fun member(s: Int,host: String,away: Boolean=false)=
        """{"t":"member","s":$s,"host":"$host","member":{"id":"alice","role":"player","connected":${!away}}}"""
    private fun act(s: Int,seq: Int,from: String,x: Int)=
        """{"t":"act","m":"$from","s":$s,"id":"r$seq","n":1,"seq":$seq,"a":${a(x)},"h":"h$x"}"""

    /** Between matches the pitch still gives whoever joins the last match and its log, as the
     *  dev server did on 2026-12-24: the lobby opens, and the next match starts. */
    @Test fun aPitchBetweenMatchesOpensInItsLobby() {
        val rig=Rig(emptyList())
        rig.get("""{"t":"joined","s":6,"v":2,"host":"alice","members":$members,"doc":{"started":false,"match":null},""" +
            """"match":{"n":1,"seq":1,"h":"h1","over":true,"full":true,"snap":"s1","log":1}}""")
        rig.get("""{"t":"log","n":1,"i":0,"of":1,"start":{"snap":"s0","h0":"h0","meta":{"engine":"3.2"},"hosts":["alice"]},"acts":[${act(5,1,"alice",1)}]}""")
        assertEquals(null,rig.pitch.ended?.toString())
        assertEquals(0,rig.pitch.n)
        assertTrue(rig.pitch.live)
    }

    /** While a player is away the host throws for them. The one away comes back and hosts
     *  again, and a throw made just before that arrives just after: the pitch kept it, so it
     *  counts here too. Later, the same throw is refused as any other. */
    @Test fun aStandInsThrowCountsJustAfterTheHostChanges() {
        for (wait in listOf(0L,Tunes.HOST_LATE_MS,Tunes.HOST_LATE_MS+1)) {
            val rig=Rig(listOf(a(1) to "h1"))
            rig.engine.hostActs="carol"
            rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
            rig.get(started)
            rig.get(member(4,"carol",away=true))
            rig.now+=60_000
            rig.get(member(5,"alice"))
            rig.now+=wait
            rig.get(act(6,1,"carol",1))
            val counts=wait<=Tunes.HOST_LATE_MS
            assertEquals("after $wait ms",if (counts) 1 else 0,rig.pitch.seq)
            assertEquals("after $wait ms",if (counts) null else "This match is out of step.",rig.pitch.ended?.optString("code"))
        }
    }

    /** One that never hosted this match gains nothing from a change of host. */
    @Test fun aThrowFromOneWhoNeverHostedIsRefusedAsTheHostChanges() {
        val rig=Rig(listOf(a(1) to "h1"))
        rig.engine.hostActs="dave"
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.get(member(4,"carol",away=true))
        rig.get(act(5,1,"dave",1))
        assertEquals(0,rig.pitch.seq)
        assertEquals("This match is out of step.",rig.pitch.ended?.optString("code"))
    }

    /** The frames wait behind a playback: it is when they arrived that counts. */
    @Test fun aStandInsThrowThatWaitedBehindAPlaybackCounts() {
        val rig=Rig(listOf(a(1) to "h1"))
        rig.engine.hostActs="carol"
        rig.get("""{"t":"joined","s":2,"v":0,"host":"alice","members":$members}""")
        rig.get(started)
        rig.get(member(4,"carol",away=true))
        var playing=false
        rig.pitch.available={ !playing }
        rig.pitch.controlChanged={ playing=true }
        rig.get(member(5,"alice"))
        rig.now+=1_000
        rig.sockets.last().let { it.second.onMessage(it.first,act(6,1,"carol",1)) }
        rig.scheduler.advanceTimeBy(50)
        assertEquals(0,rig.pitch.seq)
        rig.now+=30_000
        playing=false
        rig.scheduler.advanceTimeBy(50)
        assertEquals(1,rig.pitch.seq)
        assertEquals(null,rig.pitch.ended)
    }

    private class Memory: Credentials {
        val map=mutableMapOf<String,String>()
        override fun read(key: String)=map[key]
        override fun put(key: String, value: String?) { if (value==null) map.remove(key) else map[key]=value }
    }

    private class Socket(val out: MutableList<JSONObject>): WebSocket {
        var gone=false
        override fun request()=Request.Builder().url("http://127.0.0.1/ws").build()
        override fun queueSize()=0L
        override fun send(text: String): Boolean { if (gone) return false; out+=JSONObject(text); return true }
        override fun send(bytes: ByteString)=false
        override fun close(code: Int, reason: String?): Boolean { gone=true; return true }
        override fun cancel() { gone=true }
    }

    /** The engine, as far as the wire needs it: every action taken, the fixture's hashes. */
    private class Stand(val hashes: List<Pair<JSONObject,String>>): Lua {
        override val version="3.2.0"
        var hash=""
        var nextDoc: JSONObject?=null
        var lastCtx: JSONObject?=null
        /** A member whose actions stand only while it is host (the engine's senderMay). */
        var hostActs: String?=null
        var need=JSONObject().put("kind","throw")
        override fun call(method: String, argument: JSONObject?): JSONObject {
            val value: Any? = when (method) {
                "pitch.announce" -> JSONObject()
                "pitch.mayAct" -> true
                "pitch.controlFor" -> JSONObject().put("sides",JSONArray()).put("cpu",false)
                "pitch.lobbyOf" -> JSONObject()
                "need" -> return need
                "hash" -> return JSONObject().put("hash",hash)
                "names.check" -> return JSONObject().put("allowed",true).put("names",JSONArray())
                "applyFrom" -> {
                    val a=argument!!.getJSONObject("a")
                    lastCtx=argument.optJSONObject("ctx")
                    val host=lastCtx?.opt("host")
                    val hosts=if (host is JSONArray) (0 until host.length()).map { host.get(it) } else listOf(host)
                    if (argument.optString("from")==hostActs && hostActs !in hosts)
                        return JSONObject().put("ok",false).put("why","a throw for the other side")
                    hash=hashes.firstOrNull { same(it.first,a) }?.second ?: return JSONObject().put("ok",false)
                    return JSONObject().put("ok",true)
                }
                "rebuild" -> {
                    hash=argument!!.getJSONObject("head").optString("h")
                    return JSONObject().put("ok",true).put("hash",hash)
                }
                "setControl","setView" -> return JSONObject()
                else -> if (method.startsWith("pitch.") && nextDoc!=null) nextDoc.also { nextDoc=null }
                    else error("the stand-in engine has no $method")
            }
            return JSONObject().put("value",value)
        }
    }

    private fun JSONObject.list(key: String)=optJSONArray(key)?.let { a -> (0 until a.length()).map { a.get(it) } }.orEmpty()

    private fun replay(name: String) {
        val d=JSONObject(javaClass.getResource("/conformance/$name.json")!!.readText())
        val you=d.getString("you")
        val mine=d.getJSONArray("frames").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { it.optString("conn")==you }
        val all=d.getJSONArray("frames").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        // The fixture's host builds START and READY in the web UI. Install the
        // identical server start broadcast, then exercise our real setThrow.
        val steps=if (name!="throw-locked") mine else mine.mapNotNull { step ->
            val frame=step.getJSONObject("frame")
            when {
                frame.getString("t")=="start" -> all.single { it.optString("dir")=="server->client" &&
                    it.getJSONObject("frame").optString("t")=="start" && it.optString("conn")=="bob" }
                frame.optString("re")=="start" && frame.optString("t")=="ok" -> null
                frame.getString("t")=="me" -> JSONObject(step.toString()).also {
                    it.getJSONObject("frame").getJSONObject("me").remove("ready")
                }
                else -> step
            }
        }
        // every action the fixture shows, with the hash after it
        val hashes=all.mapNotNull { it.optJSONObject("frame") }.flatMap { f ->
            listOfNotNull(f.takeIf { it.optString("t")=="act" })+
                f.optJSONObject("match")?.optJSONArray("acts")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()+
                (if (f.optString("t")=="log") f.getJSONArray("acts").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } else emptyList())
        }.filter { it.has("a") }.map { it.getJSONObject("a") to it.getString("h") }

        val firstJoin=steps.first().getJSONObject("frame")
        check(firstJoin.getString("t")=="join")
        val role=firstJoin.optString("role","player")
        val code=d.getString("pitch")
        val vault=Memory()
        val memberKey="pitch.$code.$role"
        vault.put(memberKey,firstJoin.getString("member"))
        firstJoin.optString("key").takeIf { it.isNotEmpty() }?.let { vault.put("$memberKey.key",it) }

        val scheduler=TestCoroutineScheduler()
        val scope=CoroutineScope(StandardTestDispatcher(scheduler)+Job())
        val engine=Stand(hashes)
        val api=Transport(Endpoints.debug,vault,"3.2.0")
        val pitch=Pitch(api,engine,scope,code,role=="observer",firstJoin.getJSONObject("me").optString("name"),"standard","",false)
        val out=mutableListOf<JSONObject>()
        val sockets=mutableListOf<Pair<Socket,WebSocketListener>>()
        pitch.open={ _,listener ->
            val socket=Socket(out)
            sockets+=socket to listener
            listener.onOpen(socket,Response.Builder().request(socket.request()).protocol(Protocol.HTTP_1_1).code(101).message("").build())
            socket
        }
        val ids=mutableMapOf<String,String>()
        fun mapped(id: String)=ids[id] ?: id
        var read=0
        val done=mutableSetOf<Int>()
        fun app(i: Int) {
            if (!done.add(i)) return
            val f=steps[i].getJSONObject("frame")
            when (f.getString("t")) {
                "act" -> { engine.hash=f.getString("h"); pitch.act(f.getJSONObject("a"),JSONObject().put("hash",f.getString("h")).put("snap",f.optString("snap"))) }
                "set" -> { engine.nextDoc=f.getJSONObject("doc"); pitch.edit("set",JSONObject()) }
                "me" -> pitch.setThrow(f.getJSONObject("me").optString("throw","standard"))
                else -> fail("an app ${f.getString("t")} is not played by this test")
            }
        }

        pitch.connect()
        scheduler.runCurrent()
        for ((i,step) in steps.withIndex()) {
            val socket=sockets.lastOrNull()
            when {
                step.optString("event")=="drop" -> {
                    socket!!.first.gone=true
                    socket.second.onFailure(socket.first,IOException("dropped"),null)
                    scheduler.runCurrent()
                }
                step.has("close") -> {
                    val c=step.getJSONObject("close")
                    socket!!.second.onClosed(socket.first,c.getInt("code"),c.optString("reason"))
                    scheduler.runCurrent()
                }
                step.optString("dir")=="client->server" -> {
                    if (step.optString("cause")=="app") app(i)
                    var waited=0L
                    while (out.size<=read && waited<60_000) { scheduler.advanceTimeBy(100); scheduler.runCurrent(); waited+=100 }
                    val want=step.getJSONObject("frame")
                    assertTrue("step $i: no ${want.getString("t")} was sent",out.size>read)
                    val got=out[read++]
                    // the id of a write is the client's own (README "The form"), checked or not
                    if (want.has("id") && got.has("id") && want.getString("id") !in ids) ids[want.getString("id")]=got.getString("id")
                    for (k in step.getJSONArray("check").let { a -> (0 until a.length()).map { a.getString(it) } }) {
                        if (k=="id") {
                            val mine=got.optString("id")
                            if (want.getString("id") in ids) assertEquals("step $i id",ids[want.getString("id")],mine)
                            else ids[want.getString("id")]=mine
                        } else assertTrue("step $i ${want.getString("t")}.$k: sent ${got.opt(k)}, the fixture has ${want.opt(k)}",
                            same(want.opt(k),got.opt(k)))
                    }
                }
                step.optString("dir")=="server->client" -> {
                    if (step.optBoolean("lost")) continue
                    val f=JSONObject(step.getJSONObject("frame").toString())
                    if (f.has("id")) f.put("id",mapped(f.getString("id")))
                    socket!!.second.onMessage(socket.first,f.toString())
                    // an action the player sent before this one came in (the fixture's note says so)
                    val next=steps.getOrNull(i+1)
                    if (next?.optString("cause")=="app" && next.optString("note").contains("before this client applied")) app(i+1)
                    scheduler.runCurrent()
                }
            }
        }
        scheduler.runCurrent()

        val e=d.getJSONObject("expect")
        val first=firstJoin.getString("member")
        e.optJSONObject("throw")?.let { expected ->
            assertEquals(expected.getString("asked"),out.last { it.optString("t")=="me" }
                .getJSONObject("me").getString("throw"))
            val kept=pitch.members.objects().single { it.getString("id")==first }.getJSONObject("me")
            assertEquals(expected.getString("kept"),kept.getString("throw"))
        }
        if (e.has("joined")) assertEquals("joined",e.getBoolean("joined"),pitch.connected)
        when (e.optString("member")) {
            "kept" -> assertEquals("member",first,pitch.you)
            "new" -> assertTrue("a new member",pitch.you!=first)
        }
        if (e.optBoolean("keyKept")) {
            val key=steps.map { it.optJSONObject("frame") }.lastOrNull { it?.optString("t")=="joined" }!!.getString("key")
            assertEquals("key",key,vault.read("$memberKey.key"))
        }
        if (e.has("host")) assertEquals("host",e.getString("host"),pitch.host)
        if (e.has("s")) assertEquals("s",e.getInt("s"),pitch.serial)
        e.optJSONObject("head")?.let { h ->
            assertEquals("head n",h.getInt("n"),pitch.n)
            assertEquals("head seq",h.getInt("seq"),pitch.seq)
            assertEquals("head h",h.getString("h"),engine.hash)
        }
        if (e.has("outbox")) assertEquals("outbox",e.list("outbox").map { mapped(it as String) },pitch.outbox)
        e.optJSONObject("refused")?.let { r ->
            assertEquals("refused id",mapped(r.getString("id")),pitch.refused?.optString("id"))
            assertEquals("refused why",r.getString("why"),pitch.refused?.optString("why"))
        }
        if (e.has("resyncs")) assertEquals("resyncs",e.getInt("resyncs"),out.count { it.optString("t")=="resync" })
        e.optJSONObject("log")?.let { l ->
            assertEquals("log n",l.getInt("n"),pitch.n)
            assertEquals("log acts",l.getInt("acts"),pitch.log.length())
            assertEquals("log hosts",l.list("hosts"),pitch.start.list("hosts"))
        }
        e.optJSONObject("write")?.let { w ->
            assertEquals("write landed",w.getBoolean("landed"),pitch.lastWrite?.optBoolean("landed"))
            if (w.has("error")) assertEquals("write error",w.getString("error"),pitch.lastWrite?.optString("error"))
        }
        if (e.has("final")) {
            assertEquals("final",e.getString("final"),pitch.ended?.optString("code"))
            if (e.has("why")) assertEquals("why",e.getString("why"),pitch.ended?.optString("why"))
        }
        if (e.has("reconnects")) {
            val before=sockets.size
            scheduler.advanceTimeBy(120_000); scheduler.runCurrent()
            assertEquals("reconnects",e.getBoolean("reconnects"),sockets.size>before)
        }
    }
}
