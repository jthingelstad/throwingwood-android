package com.throwingwood.desktop

import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okhttp3.mockwebserver.Dispatcher
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/** An emote's picture is asked for once by its tile: a dropped line must not leave it blank. */
class DroppedArtTest {
    private val nobody=object:Credentials {
        override fun read(key:String):String?=null
        override fun put(key:String,value:String?) {}
    }
    private fun server(vararg answers:MockResponse,from:Dispatcher?=null,test:suspend (MockWebServer,Transport,java.io.File)->Unit) {
        val dir=Files.createTempDirectory("art").toFile()
        val server=MockWebServer()
        if(from!=null)server.dispatcher=from else answers.forEach(server::enqueue)
        server.start(InetAddress.getByName("127.0.0.1"),0)
        try {
            val http="http://127.0.0.1:${server.port}"
            runBlocking { test(server,Transport(Endpoints(http,http.replace("http","ws"),http,true),nobody,"test"),dir) }
        } finally { server.shutdown();dir.deleteRecursively() }
    }
    private fun dropped()=MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

    @Test fun aPictureIsAskedForAgain()=server(dropped(),dropped(),MockResponse().setBody("picture")) {server,api,dir->
        assertEquals("picture",api.file(dir,"art/emotes/stills/one.png").readText())
        assertEquals(3,server.requestCount)
    }
    @Test fun aPictureCutOffHalfwayIsAskedForAgain()=server(
        MockResponse().setBody("picture".repeat(4000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        MockResponse().setBody("picture")) {server,api,dir->
        assertEquals("picture",api.file(dir,"art/emotes/stills/one.png").readText())
        assertEquals(2,server.requestCount)
    }
    @Test fun sixAreAskedForAtATime() {
        val now=AtomicInteger();val most=AtomicInteger()
        val answer=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest):MockResponse {
                most.accumulateAndGet(now.incrementAndGet(),::maxOf)
                Thread.sleep(20)
                now.decrementAndGet()
                return MockResponse().setBody(request.path!!)
            }
        }
        server(from=answer) {_,api,dir->
            coroutineScope { (1..40).map {n->async { assertEquals("/art/emotes/stills/$n.png",api.file(dir,"art/emotes/stills/$n.png").readText()) }}.awaitAll() }
        }
        assertTrue(most.get() in 2..6,"${most.get()} at once")
    }
    /** A server that closes each line without saying so leaves dead ones behind to be picked again. */
    @Test fun aLineTheServerClosedIsNotTheEnd() {
        val answer=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest)=MockResponse().setBody("picture").setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
        }
        server(from=answer) {_,api,dir->
            coroutineScope { (1..90).map {n->async { assertEquals("picture",api.file(dir,"art/emotes/stills/$n.png").readText()) }}.awaitAll() }
        }
    }
    @Test fun threeDropsAreTheEnd()=server(dropped(),dropped(),dropped()) {server,api,dir->
        assertFailsWith<IOException> { api.file(dir,"art/emotes/stills/one.png") }
        assertEquals(3,server.requestCount)
    }
}
