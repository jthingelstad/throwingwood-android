package com.throwingwood.desktop

import com.throwingwood.app.Game
import com.throwingwood.app.Page
import com.throwingwood.engine.*
import com.throwingwood.pitch.Endpoints
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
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
        server.enqueue(MockResponse().setBody("""{"pitch":{"code":"abcdefgh"}}"""))
        repeat(2) { server.enqueue(MockResponse().withWebSocketUpgrade(handler)) }
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    repeat(2) { index ->
                        Game(dir.toFile(),local).use { game ->
                            if(index==0)game.make() else game.join("abcdefgh")
                            withTimeout(5000) { while(game.pitch?.connected!=true)delay(10) }
                            assertEquals(Page.LOBBY,game.page)
                            assertTrue(game.pitch!!.mine)
                            game.home()
                        }
                    }
                }
            }
            val first=joins.remove()
            val second=joins.remove()
            assertFalse(first.has("card"))
            assertTrue(first.optBoolean("create"))
            assertEquals(first.str("member"),second.str("member"))
            assertEquals("local-test",second.str("key"))
            for (file in dir.resolve("guests").toFile().listFiles()!!) {
                assertEquals("rw-------",PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
            }
        } finally {
            server.shutdown()
            dir.toFile().deleteRecursively()
        }
    }
}
