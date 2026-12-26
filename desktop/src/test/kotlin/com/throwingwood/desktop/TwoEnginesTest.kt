package com.throwingwood.desktop

import com.throwingwood.app.Game
import com.throwingwood.app.Page
import com.throwingwood.app.strings
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Endpoints
import com.throwingwood.pitch.EngineWords
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/**
 * Two engines in one build (docs/ENGINES.md), with real engines (`twoEngines`): the build's
 * own two, or while it carries one its newest and a relabelled copy one minor below, or with
 * TW_NEWER_ENGINE an untagged kubb-engine as the newest. A kept solo match reopens on its
 * own engine, one this build does not carry is refused, and a pitch plays on the newest
 * engine its host and players share, each client on that engine's own Lua state.
 */
class TwoEnginesTest {
    private val dir=Files.createTempDirectory("two-engines").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }
    private fun two(name:String)=twoEngines(File(dir,"engines-$name"))

    @Test fun webTransitionOnTheTwoPackagedEngines() {
        val fixture=JSONObject(checkNotNull(javaClass.getResourceAsStream("/pitch-transition.json")).bufferedReader().use { it.readText() })
        EngineCatalog().use { catalog ->
            val games=fixture.getJSONArray("games").objects()
            assertEquals(listOf("3.2","3.3"),games.map { it.str("minor") }.toList())
            for (game in games) {
                val engine=catalog.engine(game.str("minor"))
                engine.call("new",fixture.child("start"))
                assertEquals(game.str("initial"),engine.call("hash").str("hash"))
                val steps=game.getJSONArray("actions")
                assertEquals(2,steps.length())
                for (step in steps.objects()) {
                    val need=engine.call("apply",step.child("action")).child("need")
                    assertEquals(step.getInt("turn"),need.getInt("turn"))
                    assertEquals(step.str("side"),need.str("side"))
                    assertEquals(step.str("hash"),engine.call("hash").str("hash"))
                }
            }
        }
    }

    @Test fun aKeptSoloMatchOnTheOlderEngineReopensOnIt() {
        val games=File(dir,"player")
        val catalog=two("solo")
        val (newest,old)=catalog.carries
        Game(games,carried=catalog).use { g ->
            g.useEngine(g.engines.engine(old))
            g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Mighty Maple",1001))
            assertEquals(old,EngineCatalog.majorMinor(g.session.track.str("engine")))
            assertTrue(g.saveExists)
        }
        // a build without that engine says it is an old match, changing nothing
        val alone=two("alone").let { it.alone(it.newest) }
        Game(games,carried=alone).use { g ->
            g.play(resume=true)
            assertEquals(EngineWords.OLD_REPLAY,g.error)
            assertEquals(Page.PLAY,g.page)
            assertTrue(g.saveExists)
            assertEquals(listOf(newest),g.engines.carries)
        }
        Game(games,carried=two("solo-again")).use { g ->
            assertNull(g.engines.loaded(old),"an older engine is made only when a match needs it")
            g.play(resume=true)
            assertEquals("",g.error)
            assertEquals(Page.BOARD,g.page)
            assertEquals(old,g.session.engine.minor)
            assertEquals(g.session.track.str("hash"),g.session.engine.call("hash").str("hash"))
            assertNotSame(g.engine,g.session.engine)
            // the next match and practice start on the newest
            g.play(resume=false)
            assertEquals(newest,g.session.engine.minor)
            g.practice()
            assertEquals(newest,g.session.engine.minor)
        }
    }

    /** One that carries the older engine alone (the App Store's 3.2) seated: the pitch plays the older. */
    @Test fun aPlayerWithTheOlderEngineAloneTakesThePitchToIt() {
        val both=two("host")
        val old=both.carries.last()
        play(both,two("guest").let { it.alone(old) },old)
    }

    /** The older client hosts: the one that carries both speaks down so its START passes. */
    @Test fun anOlderHostStartsAMatchThatTheNewerClientPlaysOnTheOlderEngine() {
        val both=two("guest")
        val old=both.carries.last()
        play(two("host").let { it.alone(old) },both,old)
    }

    @Test fun a33OnlyHostAnd4GuestBothUseTheLegacyStroke() {
        if("3.3" !in Supported.older)return
        play(two("host").let { it.alone("3.3") },two("guest"),"3.3")
    }

    @Test fun everyoneCarryingBothPlaysTheNewest() {
        val one=two("host")
        play(one,two("guest"),one.newest)
    }

    /**
     * A relay that only acknowledges and forwards (as GuestTest's) and merges each member's
     * `me` as the pitch server does, field by field, telling everyone. [host] joins first and
     * hosts; both sit and play two throws, which must land on the same hash in both.
     */
    private fun play(host:EngineCatalog,guest:EngineCatalog,expected:String) {
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        val sock=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        var hostId=""
        var seq=0
        val handler=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                when (val t=p.str("t")) {
                    "join" -> {
                        sock[webSocket]=p.str("member")
                        if (p.optBoolean("create")) hostId=p.str("member")
                        members.put(obj("id" to p.str("member"),"me" to p.child("me"),"connected" to true,"role" to "player"))
                        if (members.length()==2) for (ws in sock.keys) ws.send(obj("t" to "joined","host" to hostId,
                            "s" to seq,"v" to seq,"members" to members,"doc" to obj()).toString())
                    }
                    "me" -> {
                        val m=members.objects().first { it.str("id")==sock[webSocket] }
                        p.child("me").let { me -> me.keys().forEach { m.child("me").put(it,me.get(it)) } }
                        seq++
                        for (ws in sock.keys) ws.send(obj("t" to "member","member" to m,"host" to hostId,"s" to seq).toString())
                    }
                    "start","act","set" -> {
                        seq++
                        for(ws in sock.keys) {
                            val body=if(ws===webSocket) obj("t" to "ok","id" to p.str("id")) else
                                JSONObject(text).put("t",if(t=="set")"doc" else t).put("m",sock.getValue(webSocket))
                            ws.send(body.put("s",seq).put("v",seq).toString())
                        }
                    }
                }
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        repeat(2){server.enqueue(MockResponse().withWebSocketUpgrade(handler))}
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    Game(File(dir,"a"),local,carried=host).use { one ->
                        Game(File(dir,"b"),local,carried=guest).use { two ->
                            val games=listOf(one,two)
                            suspend fun until(label:String,predicate:()->Boolean) {
                                repeat(1500) {
                                    for(g in games) if(g.session.busy) g.session.tick(.1)
                                    if(predicate())return
                                    delay(10)
                                }
                                error(label+" "+games.joinToString { "${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}" })
                            }
                            one.join("abcdefgh",make=true)
                            two.join("abcdefgh")
                            until("join"){games.all {it.pitch?.canWrite==true}}
                            assertTrue(one.pitch!!.mine)
                            for((side,g) in listOf("A" to one,"B" to two)) {
                                g.pitch!!.edit("joinTeam",obj("id" to g.pitch!!.you,"side" to side))
                                until("seat $side") {games.all {it.pitch!!.canWrite && g.pitch!!.you in it.pitch!!.doc.child("teams").strings(side)}}
                            }
                            // each client works out the same next engine; the host's view counts
                            until("the pitch's engine") { one.pitch!!.nextEngine==expected &&
                                one.pitch!!.members.objects().all { m -> EngineCatalog.majorMinor(m.child("me").str("engine"))==expected } }
                            // the real engines' cards: a relabelled copy lacks nothing the newest has; a
                            // build's own older engine lacks the newest's new settings (3.2: Kubb Stacking),
                            // shown to a client that carries both while the pitch plays the older, none on
                            if (System.getenv("TW_NEWER_ENGINE").isNullOrBlank()) for(g in games) {
                                val rows=g.pitch!!.newerRows("day")
                                if (Supported.older.isNotEmpty() && g.engines.carries.size>1 && expected=="3.2") {
                                    assertTrue(rows.isNotEmpty())
                                    assertTrue(rows.none { it.on })
                                } else assertEquals(emptyList(),rows)
                            }
                            else for(g in games) g.pitch!!.newerRows("day")
                            one.pitch!!.start(stamp())
                            until("start"){games.all {it.page==Page.BOARD}}
                            for(g in games) {
                                assertEquals(expected,g.pitch!!.matchEngine?.minor)
                                assertEquals(expected,g.session.engine.minor)
                                assertSame(g.engines.engine(expected),g.session.engine)
                            }
                            assertEquals(expected,one.pitch!!.match.str("engine"))
                            for (n in 1..2) {
                                until("ready $n"){games.count { it.session.ready }==1}
                                val player=games.first { it.session.ready }
                                assertEquals(expected=="4.1",player.session.usesHand)
                                val dial=player.session.state.child("dial")
                                val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                                val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                                fun tap(time:Double)=player.press(Press(Control.SPACE,Source.KEYBOARD,time))
                                tap(10.0)
                                val timing=dial.child("timing")
                                val back=timing.num("back",power)
                                val arm=10+back/timing.num("descent",90.0)
                                tap(arm)
                                tap(arm+(back+timing.num("stop",stop))/timing.num("sweep",400.0))
                                until("throw $n"){games.all {it.pitch!!.seq==n && !it.session.busy}}
                                assertEquals(one.session.engine.call("hash").str("hash"),two.session.engine.call("hash").str("hash"))
                            }
                            // home again: the board is the newest's
                            for(g in games) { g.home(); assertSame(g.engine,g.session.engine) }
                        }
                    }
                }
            }
        } finally { server.shutdown() }
    }
}
