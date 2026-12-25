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
import kotlin.random.Random
import kotlin.test.*

/** The host's own writes to the lobby, through the real engine's reducers. */
class LobbySeatsPitchTest {
    private fun hosting(doc:JSONObject,play:Pitch.()->Unit):JSONObject {
        val dir=Files.createTempDirectory("lobby-seats").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val sets=ConcurrentLinkedQueue<JSONObject>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener() {
            override fun onMessage(webSocket:WebSocket,text:String) {
                val p=JSONObject(text)
                if(p.str("t")=="set")sets.add(p.child("doc"))
                if(p.str("t")!="join")return
                val me=p.str("member")
                val members=JSONArray()
                for(id in listOf(me,"bob","cat","dan"))members.put(obj("id" to id,"me" to p.child("me"),"role" to "player","connected" to true))
                webSocket.send(obj("t" to "joined","host" to me,"s" to 1,"v" to 1,"members" to members,
                    "doc" to JSONObject(doc.toString().replace("ME",me))).toString())
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) {webSocket.close(1000,null)}
        }))
        val engine=Engine()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default.limitedParallelism(1))
        try {
            val api=Transport(Endpoints(http,http.replace("http","ws"),http,true),Vault(dir),engine.version,client="desktop")
            val pitch=Pitch(api,engine,scope,"abcdefgh",false,"Tall Pine","standard","",true)
            runBlocking {
                withContext(scope.coroutineContext) {pitch.connect()}
                withTimeout(5000) {while(!pitch.canWrite || !pitch.mine)delay(10)}
                withContext(scope.coroutineContext) {pitch.play()}
                withTimeout(5000) {while(sets.isEmpty())delay(10)}
            }
            pitch.leave()
            return sets.first()
        } finally {scope.cancel();engine.close();server.shutdown();dir.deleteRecursively()}
    }
    private fun doc(a:List<String>,b:List<String>)=obj("teams" to obj("A" to JSONArray(a),"B" to JSONArray(b)))
    private fun JSONObject.side(s:String)=child("teams").getJSONArray(s).let {l->List(l.length()) {l.getString(it)}}

    @Test fun sittingOutLeavesTheSeat() {
        val next=hosting(doc(listOf("ME"),listOf("bob"))) {edit("joinTeam",obj("id" to you,"side" to JSONObject.NULL))}
        assertEquals(emptyList(),next.side("A"))
        assertEquals(listOf("bob"),next.side("B"))
    }
    @Test fun shufflingDealsPeopleToOtherSides() {
        val next=hosting(doc(listOf("ME","bob"),listOf("cat","dan"))) {assertTrue(shuffleTeams(Random(4)))}
        assertEquals(4,(next.side("A")+next.side("B")).toSet().size)
        assertEquals(2,next.side("A").size)
        assertNotEquals(setOf("cat","dan"),next.side("B").toSet())
    }
    @Test fun aNewNearbyPitchStaysOpenAsItsRecordSays() {
        val next=hosting(obj()) {setOut(obj("bestOf" to 3),obj("scene" to "beach","mode" to "nearby","open" to true,"name" to null,"tag" to null))}
        assertTrue(next.optBoolean("open"))
        assertEquals("beach",next.child("settings").str("scene"))
    }
}
