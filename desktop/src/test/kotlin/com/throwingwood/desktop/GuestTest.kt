package com.throwingwood.desktop

import com.throwingwood.app.Game
import com.throwingwood.app.Page
import com.throwingwood.engine.*
import com.throwingwood.pitch.Checkpoints
import com.throwingwood.pitch.Endpoints
import com.throwingwood.app.strings
import com.throwingwood.input.*
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.*

class GuestTest {
    @Test fun quickPitchHandshakeAndReconnect() {
        val dir=Files.createTempDirectory("guests")
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        val joins=java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        val handler=object:WebSocketListener() {
            override fun onMessage(webSocket:WebSocket,text:String) {
                val packet=JSONObject(text)
                if(packet.str("t")!="join")return
                joins.add(packet)
                val member=packet.str("member")
                webSocket.send(obj("t" to "joined","host" to member,"s" to 1,"v" to 1,
                    "members" to JSONArray().put(obj("id" to member,"me" to packet.child("me"))),
                    "key" to "local-test","doc" to obj()).toString())
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        val creates=java.util.concurrent.atomic.AtomicInteger()
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request:RecordedRequest)=when {
                request.path=="/api/pitches" && request.method=="POST" -> {
                    creates.incrementAndGet()
                    MockResponse().setBody("""{"pitch":{"code":"abcdefgh"}}""")
                }
                request.getHeader("Upgrade")=="websocket" -> MockResponse().withWebSocketUpgrade(handler)
                else -> MockResponse().setBody("{}")
            }
        }
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    repeat(2) { index ->
                        Game(dir.toFile(),local).use { game ->
                            val taught=Checkpoints(dir.toFile(),"hand-taught")
                            if(index==0) {
                                game.make()
                                assertTrue(game.session.lesson && game.session.guided)
                                assertNull(game.pitch)
                                game.home()
                                assertFalse(taught.exists)
                                assertEquals(0,creates.get())
                                taught.save(obj("handTaught" to true))
                                game.make()
                            } else {
                                taught.clear()
                                game.join("abcdefgh")
                                assertFalse(game.session.lesson)
                            }
                            withTimeout(5000) { while(game.pitch?.connected!=true)delay(10) }
                            assertEquals(Page.LOBBY,game.page)
                            assertTrue(game.pitch!!.mine)
                            game.home()
                        }
                    }
                }
            }
            assertEquals(1,creates.get())
            val first=joins.remove()
            val second=joins.remove()
            assertFalse(first.has("card"))
            assertTrue(first.optBoolean("create"))
            assertEquals(first.str("member"),second.str("member"))
            assertEquals("local-test",second.str("key"))
            for (file in dir.resolve("guests").toFile().listFiles()!!) assertOwnerOnly(file.toPath())
        } finally {
            server.shutdown()
            dir.toFile().deleteRecursively()
        }
    }

    /** This relay only acknowledges and forwards packets. Each client owns a
     * distinct engine and must independently accept the other player's throw. */
    @Test fun onlyTheCurrentGuestCanThrowAfterTheOpeningPair() {
        val dir=Files.createTempDirectory("guest-qa").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        val sock=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        var seq=0
        val handler=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                when (val t=p.str("t")) {
                    "join" -> {
                        sock[webSocket]=p.str("member")
                        members.put(obj("id" to p.str("member"), "me" to p.child("me"), "connected" to true,"role" to "player"))
                        if (members.length()==2) for (ws in sock.keys) ws.send(obj("t" to "joined","host" to sock.values.first(),
                            "s" to seq,"v" to seq,"members" to members,"doc" to obj()).toString())
                    }
                    "start","act","set" -> {
                        seq++
                        for(ws in sock.keys) {
                            val body=if(ws===webSocket) obj("t" to "ok","id" to p.str("id")) else
                                p.put("t",if(t=="set")"doc" else t).put("m",sock.getValue(webSocket))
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
                    Game(dir.resolve("a"),local).use { one ->
                        Game(dir.resolve("b"),local).use { two ->
                            val games=listOf(one,two)
                            one.join("abcdefgh",make=true)
                            two.join("abcdefgh")
                            suspend fun until(label:String,predicate:()->Boolean) {
                                repeat(1000) {
                                    for(g in games) if(g.session.busy) g.session.tick(.1)
                                    if(predicate())return
                                    delay(10)
                                }
                                error(label+" "+games.joinToString { "${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}" })
                            }
                            until("join"){games.all {it.pitch?.canWrite==true}}
                            val host=games.first { it.pitch!!.mine }
                            val other=games.first { !it.pitch!!.mine }
                            for((side,g) in listOf("A" to host,"B" to other)) {
                                g.pitch!!.edit("joinTeam",obj("id" to g.pitch!!.you,"side" to side))
                                until("seat") {games.all {it.pitch!!.canWrite && g.pitch!!.you in it.pitch!!.doc.child("teams").strings(side)}}
                            }
                            host.pitch!!.start(stamp())
                            until("start"){games.all {it.page==Page.BOARD}}
                            for (n in 1..3) {
                                until("ready"){games.count { it.session.ready }==1}
                                val player=games.first { it.session.ready }
                                assertSame(if(n<=2)host else other,player)
                                val s=player.session
                                val dial=s.state.child("dial")
                                val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                                val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                                fun tap(time:Double)=player.press(Press(Control.SPACE,Source.KEYBOARD,time))
                                tap(10.0)
                                tap(10+power/90)
                                tap(10+power/90+(power+stop)/400)
                                until("throw $n"){games.all {it.pitch!!.seq==n && !it.session.busy}}
                                assertEquals(one.engine.call("hash").str("hash"),two.engine.call("hash").str("hash"))
                            }
                        }
                    }
                }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }
}

/** 0600 where the file system is POSIX; on Windows an ACL that names only the owner. */
private fun assertOwnerOnly(path: Path) {
    if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
        assertEquals("rw-------",PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
    } else {
        val view=Files.getFileAttributeView(path,AclFileAttributeView::class.java)
        assertEquals(listOf(view.owner),view.acl.map { it.principal() }.distinct())
    }
}
