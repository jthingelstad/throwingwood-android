package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*

/**
 * One device in use (web 3.2.25, pitch server 42; API.md "The device in use", PROTOCOL.md
 * 3b and 5 "release"). A player's card refused with `409 active-elsewhere` is never a guest
 * join: the pitch waits for USE HERE. A watcher watches on as a guest. The socket's
 * `elsewhere` stops a player for good and leaves a watcher watching.
 */
class OneDeviceTest {
    private class Api(val cardRefused:Boolean) {
        val calls=ConcurrentLinkedQueue<RecordedRequest>()
        val joins=ConcurrentLinkedQueue<JSONObject>()
        @Volatile var socket:WebSocket?=null
        @Volatile var refuse=cardRefused
        val server=MockWebServer().apply {
            dispatcher=object:Dispatcher() {
                override fun dispatch(request:RecordedRequest):MockResponse {
                    val path=request.path.orEmpty()
                    if(path.startsWith("/ws")) return MockResponse().withWebSocketUpgrade(object:WebSocketListener() {
                        override fun onMessage(webSocket:WebSocket,text:String) {
                            val p=JSONObject(text)
                            if(p.str("t")!="join") return
                            joins.add(p); socket=webSocket
                            val members=JSONArray().put(obj("id" to p.str("member"),"me" to p.child("me"),"role" to p.str("role"),"connected" to true))
                            webSocket.send(obj("t" to "joined","host" to p.str("member"),"s" to 1,"v" to 1,"members" to members,"doc" to obj()).toString())
                        }
                        override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
                    })
                    calls.add(request)
                    return when(path) {
                        "/api/account/card-token" -> if(refuse) MockResponse().setResponseCode(409).setBody("""{"error":"active-elsewhere"}""")
                            else MockResponse().setBody("""{"card":"card-here"}""")
                        "/api/account/use-here" -> { refuse=false; MockResponse().setBody("""{"here":true}""") }
                        else -> MockResponse().setResponseCode(404).setBody("""{"error":"not-found"}""")
                    }
                }
            }
            start(InetAddress.getByName("127.0.0.1"),0)
        }
        val local get()="http://127.0.0.1:${server.port}".let { Endpoints(it,it.replace("http","ws"),it,true) }
    }

    private fun run(api:Api,observer:Boolean,block:suspend CoroutineScope.(Pitch)->Unit) {
        val dir=Files.createTempDirectory("one-device").toFile()
        val engine=Engine()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default.limitedParallelism(1))
        try {
            val vault=Vault(dir).also { it.put("account","tw_session=signed-in") }
            val pitch=Pitch(Transport(api.local,vault,engine.version,client="desktop"),engine,scope,"abcdefgh",observer,"Tall Pine","standard","",false)
            runBlocking { withContext(scope.coroutineContext) { pitch.connect() }; block(pitch); pitch.leave() }
        } finally { scope.cancel(); engine.close(); api.server.shutdown(); dir.deleteRecursively() }
    }
    private suspend fun until(what:String,ok:()->Boolean) { withTimeout(5000) { while(!ok()) delay(10) }.also { assertTrue(ok(),what) } }

    @Test fun aPlayerRefusedWaitsForUseHereThenJoinsWithACard() {
        val api=Api(cardRefused=true)
        run(api,observer=false) { pitch->
            until("in use elsewhere") { pitch.elsewhere }
            delay(300)
            assertTrue(api.joins.isEmpty(),"never joined as a guest")
            assertFalse(pitch.connected)
            assertEquals(ACTIVE_TITLE,pitch.status)
            val ask=api.calls.first { it.path=="/api/account/card-token" }
            assertEquals("1",ask.getHeader("x-throwing-wood-active"))
            assertEquals("abcdefgh",JSONObject(ask.body.readUtf8()).str("pitch"))
            withContext(coroutineContext) { pitch.useHere() }
            until("joined") { pitch.connected }
            assertFalse(pitch.elsewhere)
            assertEquals("card-here",api.joins.single().str("card"))
            assertEquals(listOf("/api/account/card-token","/api/account/use-here","/api/account/card-token"),api.calls.map { it.path })
        }
    }

    @Test fun aWatcherRefusedWatchesAsAGuestAndKeepsWatching() {
        val api=Api(cardRefused=true)
        run(api,observer=true) { pitch->
            until("joined") { pitch.connected }
            val join=api.joins.single()
            assertTrue(join.isNull("card") || !join.has("card"),"a guest")
            assertEquals(true,JSONObject(api.calls.first().body.readUtf8()).optBoolean("watch"))
            api.socket!!.send("""{"t":"error","code":"elsewhere"}""")
            delay(300)
            assertTrue(pitch.connected && !pitch.elsewhere,"a watcher keeps watching")
        }
    }

    @Test fun aPlayerLetGoByThePitchStopsForGood() {
        val api=Api(cardRefused=false)
        run(api,observer=false) { pitch->
            until("joined") { pitch.connected }
            api.socket!!.send("""{"t":"error","code":"elsewhere"}""")
            until("let go") { pitch.elsewhere && !pitch.connected }
            // a resync or send still due must not connect again (Codex, #23)
            withContext(coroutineContext) { pitch.connect() }
            delay(1500)
            assertEquals(1,api.joins.size,"no reconnect")
            assertTrue(pitch.elsewhere)
        }
    }
}
