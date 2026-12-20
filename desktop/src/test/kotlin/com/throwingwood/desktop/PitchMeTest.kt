package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.Endpoints
import com.throwingwood.pitch.Pitch
import com.throwingwood.pitch.Transport
import com.throwingwood.pitch.Vault
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*

/**
 * Web 3.2.22 (PROTOCOL.md section 12 item 20): a throw changed in Settings reaches the pitch
 * as `me` (`throw`, null for Standard), and a watcher's emote reaches the app with the member
 * who sent it, which picks the screen side it comes in from.
 */
class PitchMeTest {
    @Test fun theThrowGoesAsMeAndAnEmoteNamesItsSender() {
        val dir=Files.createTempDirectory("pitch-me").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        val got=ConcurrentLinkedQueue<JSONObject>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener() {
            override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                got.add(p)
                if(p.str("t")!="join") return
                val members=JSONArray().put(obj("id" to p.str("member"),"me" to p.child("me"),"role" to "player","connected" to true))
                    .put(obj("id" to "watcher-2","me" to obj("name" to "Quiet Oak"),"role" to "observer","connected" to true))
                webSocket.send(obj("t" to "joined","host" to p.str("member"),"s" to 1,"v" to 1,"members" to members,"doc" to obj()).toString())
                webSocket.send(obj("t" to "emote","id" to "wave","m" to "watcher-2").toString())
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }))
        val engine=Engine()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default.limitedParallelism(1))
        try {
            val api=Transport(local,Vault(dir),engine.version,client="desktop")
            val pitch=Pitch(api,engine,scope,"abcdefgh",false,"Tall Pine","easy","",true)
            val emotes=ConcurrentLinkedQueue<Triple<String,String,String>>()
            pitch.onEmote={ id,role,member-> emotes.add(Triple(id,role,member)) }
            runBlocking {
                withContext(scope.coroutineContext) { pitch.connect() }
                withTimeout(5000) { while(!pitch.connected || emotes.isEmpty()) delay(10) }
                assertEquals(Triple("wave","spectator","watcher-2"),emotes.single())
                assertEquals("easy",got.first { it.str("t")=="join" }.child("me").str("throw"))
                withContext(scope.coroutineContext) { pitch.setThrow("hard"); pitch.setThrow("hard"); pitch.setThrow("standard") }
                withTimeout(5000) { while(got.count { it.str("t")=="me" }<2) delay(10) }
            }
            val me=got.filter { it.str("t")=="me" }
            assertEquals(2,me.size,"a level already set is not sent again")
            assertEquals("hard",me[0].child("me").str("throw"))
            assertTrue(me[1].child("me").has("throw") && me[1].child("me").isNull("throw"),"Standard is no throw")
            assertEquals("standard",pitch.level)
            pitch.leave()
        } finally {
            scope.cancel(); engine.close(); server.shutdown(); dir.deleteRecursively()
        }
    }
}
