package com.throwingwood.desktop

import com.throwingwood.app.Game
import com.throwingwood.app.Page
import com.throwingwood.app.strings
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Endpoints
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/**
 * A throw the line took with it, with the real engine: the pitch never got it, so the join
 * that names it is answered with the whole match (PROTOCOL.md 7), and the throw is made
 * again on that and goes again. Both boards end alike. (ConformanceTest in the pitch module
 * has the throw still being computed as the line drops, and the ones that lose their place.)
 */
class DroppedThrowTest {
    private val dir=Files.createTempDirectory("dropped-throw").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test fun aThrowLostWithTheLineCountsAfterTheReconnect() {
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val sock=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        var hostId=""
        var s=0
        var doc=obj()
        var start=obj()
        val acts=mutableListOf<JSONObject>()
        var lost=0
        val relay=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                when (val t=p.str("t")) {
                    "join" -> {
                        val id=p.str("member")
                        sock[webSocket]=id
                        if (p.optBoolean("create") && hostId.isEmpty()) hostId=id
                        if (members.objects().none { it.str("id")==id })
                            members.put(obj("id" to id,"me" to p.child("me"),"connected" to true,"role" to "player"))
                        val joined=obj("t" to "joined","host" to hostId,"s" to s,"v" to s,"members" to members,"doc" to doc)
                        if (lost==0) { if (members.length()==2) for (ws in sock.keys) ws.send(joined.toString()) }
                        else {
                            assertTrue(p.getInt("seq")>acts.size,"the join names the throw the pitch never got")
                            val head=acts.lastOrNull() ?: start
                            webSocket.send(joined.put("match",obj("n" to start.get("n"),"seq" to acts.size,"h" to head.str("h"),
                                "snap" to head.str("snap"),"full" to true,"log" to 1)).toString())
                            webSocket.send(obj("t" to "log","n" to start.get("n"),"i" to 0,"of" to 1,"acts" to JSONArray(acts),
                                "start" to obj("snap" to start.str("snap"),"h0" to start.str("h"),"meta" to start.child("meta"),"hosts" to JSONArray(listOf(hostId)))).toString())
                        }
                    }
                    "start","act","set" -> {
                        if (t=="act" && lost++==0) { sock.remove(webSocket); throw IOException("the line drops") }
                        s++
                        if (p.has("doc")) doc=p.getJSONObject("doc")
                        if (t=="start") start=p
                        webSocket.send(obj("t" to "ok","id" to p.str("id"),"s" to s,"v" to s).toString())
                        val body=JSONObject(text).put("t",if (t=="set") "doc" else t).put("m",sock[webSocket]).put("s",s).put("v",s)
                        if (t=="act") acts+=body
                        for (ws in sock.keys) if (ws!==webSocket) ws.send(body.toString())
                    }
                }
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        // the app's own requests find nothing here: only the pitch's socket is answered
        server.dispatcher=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest)=if (request.path.orEmpty().startsWith("/ws")) MockResponse().withWebSocketUpgrade(relay)
                else MockResponse().setResponseCode(404)
        }
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        try {
            runBlocking { withContext(Dispatchers.Main) {
                Game(dir.resolve("a"),local).use { one -> Game(dir.resolve("b"),local).use { two ->
                    val games=listOf(one,two)
                    suspend fun until(label:String,predicate:()->Boolean) {
                        repeat(1500) {
                            for (g in games) if (g.session.busy) g.session.tick(.1)
                            if (predicate()) return
                            delay(10)
                        }
                        error(label+" "+games.joinToString { "${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}" })
                    }
                    one.join("abcdefgh",make=true)
                    two.join("abcdefgh")
                    until("join") { games.all { it.pitch?.canWrite==true } }
                    for ((side,g) in listOf("A" to one,"B" to two)) {
                        g.pitch!!.edit("joinTeam",obj("id" to g.pitch!!.you,"side" to side))
                        until("seat $side") { games.all { it.pitch!!.canWrite && g.pitch!!.you in it.pitch!!.doc.child("teams").strings(side) } }
                    }
                    one.pitch!!.start(stamp())
                    until("start") { games.all { it.page==Page.BOARD } }
                    // the first throw goes down with the line; the second shows play goes on
                    for (n in 1..2) {
                        until("ready $n") { games.count { it.session.ready }==1 }
                        val player=games.first { it.session.ready }
                        val dial=player.session.state.child("dial")
                        val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                        val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                        for (time in listOf(10.0,10+power/90,10+power/90+(power+stop)/400)) player.press(Press(Control.SPACE,Source.KEYBOARD,time))
                        until("throw $n") { games.all { it.pitch!!.seq==n && !it.session.busy } }
                        assertEquals(one.session.engine.call("hash").str("hash"),two.session.engine.call("hash").str("hash"))
                    }
                    assertEquals(3,lost,"the first throw went twice, unchanged; the second once")
                } }
            } }
        } finally { server.shutdown() }
    }
}
