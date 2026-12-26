package com.throwingwood.desktop

import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.json.JSONObject
import java.net.InetAddress
import kotlin.test.*

/** Whose games are on this device, when there is no signal to ask. */
class OwnerTest {
    @Test fun theOwnerIsKeptWithTheSessionAndGoesWithIt() {
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val store=mutableMapOf<String,String?>("account" to "tw_session=one")
        val vault=object:Credentials {
            override fun read(key:String)=store[key]
            override fun put(key:String,value:String?) { if(value==null)store.remove(key) else store[key]=value }
        }
        fun launch()=Transport(Endpoints(http,http.replace("http","ws"),http,true),vault,"test")
        fun account(id:String)=MockResponse().setBody("""{"account":{"id":"$id"}}""")
        try {
            runBlocking {
                val first=launch()
                assertEquals("",first.owner,"not heard yet")
                server.enqueue(MockResponse().setResponseCode(503))
                assertFailsWith<Refusal> { first.send("account") }
                assertEquals("",first.owner)
                server.enqueue(account("one"))
                first.send("account")
                assertEquals("one",first.owner)
                assertNull(first.player)
                first.player=JSONObject("""{"id":"one","email":"a@example.com","card":{"name":"Epic Oak","king":"day-king","city":"Des Moines"}}""")
                val offline=launch()
                assertEquals("Epic Oak",offline.player!!.child("card").str("name"),"a launch with no signal still shows them")
                assertFalse("example" in store["player"]!! || "Moines" in store["player"]!!,"by name and face alone")
                assertEquals("one",offline.owner)
                server.enqueue(MockResponse().setResponseCode(503))
                assertFailsWith<Refusal> { offline.send("account") }
                assertEquals("one",offline.owner,"a failed read takes nothing away")
                server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"signed-out"}"""))
                assertFailsWith<Refusal> { offline.send("account") }
                assertEquals("",offline.owner)
                assertFalse("owner" in store || "account" in store || "player" in store)
                assertNull(offline.player)
                server.enqueue(account("two").addHeader("Set-Cookie","tw_session=two; Max-Age=3600; Path=/"))
                offline.send("account/verify","POST",obj())
                assertEquals("two",offline.owner)
                assertEquals("two",launch().owner)
                store.remove("account")
                assertEquals("",launch().owner,"an owner without a session is nobody")
            }
        } finally { server.shutdown() }
    }
}
