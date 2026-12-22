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
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/**
 * A throw the host made for a player who was away, on its way as that player comes back and
 * hosts again, with the real engine: it counts, and both boards agree. (ConformanceTest in
 * the pitch module holds the time limit and who gains by it.)
 */
class StandInTest {
    private val dir=Files.createTempDirectory("stand-in").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test fun aStandInsThrowCountsJustAfterTheHostChanges() {
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val sock=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        var hostId=""
        var seq=0
        var late: JSONObject?=null
        fun tell(body:JSONObject) { seq++; for (ws in sock.keys) ws.send(body.put("s",seq).toString()) }
        val relay=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                val from=p.str("member").ifEmpty { sock[webSocket] ?: "" }
                when (val t=p.str("t")) {
                    "join" -> {
                        sock[webSocket]=from
                        if (p.optBoolean("create")) hostId=from
                        members.put(obj("id" to from,"me" to p.child("me"),"connected" to true,"role" to "player"))
                        if (members.length()==2) for (ws in sock.keys) ws.send(obj("t" to "joined","host" to hostId,
                            "s" to seq,"v" to seq,"members" to members,"doc" to obj()).toString())
                    }
                    "start","act","set" -> {
                        seq++
                        webSocket.send(obj("t" to "ok","id" to p.str("id"),"s" to seq,"v" to seq).toString())
                        val body=JSONObject(text).put("t",if (t=="set") "doc" else t).put("m",from).put("s",seq).put("v",seq)
                        // a throw stays on its way to the other until the test lets it go
                        if (t=="act") late=body else for (ws in sock.keys) if (ws!==webSocket) ws.send(body.toString())
                    }
                }
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        repeat(2) { server.enqueue(MockResponse().withWebSocketUpgrade(relay)) }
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
                    until("ready") { games.count { it.session.ready }==1 }
                    // the one to throw goes away, and the other hosts and throws for them
                    val away=games.first { it.session.ready }
                    val other=games.first { it!==away }
                    val gone=members.objects().first { it.str("id")==away.pitch!!.you }
                    synchronized(relay) { tell(obj("t" to "member","host" to other.pitch!!.you,"member" to JSONObject(gone.toString()).put("connected",false))) }
                    until("standing in") { other.session.ready && games.all { it.pitch!!.host==other.pitch!!.you } }
                    val dial=other.session.state.child("dial")
                    val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                    val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                    for (time in listOf(10.0,10+power/90,10+power/90+(power+stop)/400)) other.press(Press(Control.SPACE,Source.KEYBOARD,time))
                    until("thrown") { other.pitch!!.seq==1 && late!=null && !other.session.busy }
                    // back, and host again, before the throw arrives
                    synchronized(relay) {
                        for (ws in sock.keys) ws.send(obj("t" to "member","host" to away.pitch!!.you,"member" to gone,"s" to if (sock[ws]==away.pitch!!.you) seq else seq+1).toString())
                    }
                    until("back") { games.all { it.pitch!!.host==away.pitch!!.you } }
                    synchronized(relay) { for (ws in sock.keys) if (sock[ws]==away.pitch!!.you) ws.send(late!!.put("s",seq+1).toString()) }
                    until("the throw counts") { away.pitch!!.seq==1 && !away.session.busy }
                    assertTrue(away.pitch!!.connected)
                    assertEquals(other.session.engine.call("hash").str("hash"),away.session.engine.call("hash").str("hash"))
                } }
            } }
        } finally { server.shutdown() }
    }
}
