package com.throwingwood.desktop

import com.throwingwood.app.Game
import com.throwingwood.app.Page
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Endpoints
import com.throwingwood.app.strings
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/**
 * Playtest 2026-12-19, item 3: a watcher fell two turns behind the players ("I was on turn
 * 12 and the players were on turn 14"). Players skip a throw's playback; a watcher played
 * every throw it was sent at full length, with the rest after it, one after another. The
 * web's rule (throwingwood-web#552, Game.catchingUp()): a watcher with actions waiting
 * behind the one on its board skips that playback and its rest; the last one plays in full.
 *
 * Two players play four throws (the 2-4-6 opening) while the relay holds back everything it
 * sends two watchers (members with no side). Then both get the four at once and the test
 * counts the frames
 * each takes to be live: one as before the fix (never hurried), one as now.
 */
class WatcherTest {
    @Test fun aWatcherHeldBackCatchesUpWithinTheTurn() {
        val dir=Files.createTempDirectory("watcher-qa").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        val sock=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        val players=2
        val watchers=mutableSetOf<WebSocket>()
        val held=mutableMapOf<WebSocket,MutableList<String>>()
        var holding=false
        var seq=0
        val handler=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                when (val t=p.str("t")) {
                    "join" -> {
                        sock[webSocket]=p.str("member")
                        if (sock.size>players) watchers+=webSocket
                        members.put(obj("id" to p.str("member"),"me" to p.child("me"),"connected" to true,"role" to "player"))
                        if (sock.size==players+2) for (ws in sock.keys) ws.send(obj("t" to "joined","host" to sock.values.first(),
                            "s" to seq,"v" to seq,"members" to members,"doc" to obj()).toString())
                    }
                    "start","act","set" -> {
                        seq++
                        for (ws in sock.keys) {
                            val body=if (ws===webSocket) obj("t" to "ok","id" to p.str("id")) else
                                JSONObject(text).put("t",if (t=="set") "doc" else t).put("m",sock.getValue(webSocket))
                            val out=body.put("s",seq).put("v",seq).toString()
                            if (holding && ws in watchers) held.getOrPut(ws) { mutableListOf() }.add(out) else ws.send(out)
                        }
                        if (t=="start") holding=true
                    }
                }
            }
            @Synchronized fun release() { holding=false; for ((ws,list) in held) list.forEach { ws.send(it) }; held.clear() }
            @Synchronized fun joins()=sock.size
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        repeat(players+2) { server.enqueue(MockResponse().withWebSocketUpgrade(handler)) }
        val throws=4
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    val games=List(players+2) { Game(dir.resolve("g$it"),local) }
                    try {
                        val (host,other,before,now)=games
                        val seated=listOf(host,other)
                        suspend fun until(label:String,predicate:()->Boolean) {
                            repeat(1000) {
                                for (g in seated) if (g.session.busy) g.session.tick(.1)
                                if (predicate()) return
                                delay(10)
                            }
                            error(label+" "+games.joinToString { "${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}" })
                        }
                        // one at a time, so the first is the host
                        for ((i,g) in games.withIndex()) {
                            g.join("abcdefgh",make=i==0)
                            until("join $i") { handler.joins()==i+1 }
                        }
                        until("joined") { games.all { it.pitch?.connected==true } }
                        assertTrue(host.pitch!!.mine)
                        for ((side,g) in listOf("A" to host,"B" to other)) {
                            g.pitch!!.edit("joinTeam",obj("id" to g.pitch!!.you,"side" to side))
                            until("seat") { games.all { it.pitch!!.connected && g.pitch!!.you in it.pitch!!.doc.child("teams").strings(side) } }
                        }
                        host.pitch!!.start(stamp())
                        until("start") { games.all { it.page==Page.BOARD } }
                        for (g in seated) assertFalse(g.pitch!!.watching)
                        for (g in listOf(before,now)) assertTrue(g.pitch!!.watching)
                        // the watcher as it was before the fix: never hurried
                        before.session.hurry={ false }
                        for (n in 1..throws) {
                            until("ready $n") { seated.count { it.session.ready }==1 }
                            val player=seated.first { it.session.ready }
                            val dial=player.session.state.child("dial")
                            val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                            val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                            fun tap(time:Double)=player.press(Press(Control.SPACE,Source.KEYBOARD,time))
                            tap(10.0)
                            tap(10+power/90)
                            tap(10+power/90+(power+stop)/400)
                            until("throw $n") { seated.all { it.pitch!!.seq==n && !it.session.busy } }
                        }
                        handler.release()
                        for (g in listOf(before,now))
                            until("received") { g.pitch!!.seq+g.pitch!!.backlog==throws }
                        assertTrue(now.pitch!!.behind)
                        // frames of a 60 Hz board until the watcher shows the last throw, rested
                        fun live(g:Game):Double {
                            var t=0.0
                            while (g.pitch!!.seq<throws || g.session.busy) {
                                g.session.tick(1.0/60); t+=1.0/60
                                check(t<300) { "never caught up: ${g.pitch!!.seq}" }
                            }
                            return t
                        }
                        val slow=live(before)
                        val fast=live(now)
                        println("watcher back to live: $slow s before the fix, $fast s now")
                        val hash=host.engine.call("hash").str("hash")
                        for (g in games) assertEquals(hash,g.engine.call("hash").str("hash"))
                        assertFalse(now.pitch!!.behind)
                        // the last throw plays in full, its rest after it included
                        assertTrue(fast>=.8,"the last throw was cut short: $fast s")
                        // the others are skipped: about one throw's time, not four
                        assertTrue(fast<slow/2.5,"not caught up: $fast s against $slow s")
                    } finally { games.forEach { it.close() } }
                }
            }
        } finally { server.shutdown(); dir.deleteRecursively() }
    }
}
