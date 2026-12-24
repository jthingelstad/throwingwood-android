package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/** Two players, one spectator and one who cannot move. The relay never
 * supplies a stamp on a move, including the host's acknowledgement. */
class TransferTest {
    private val first="abcdefgh"
    private val second="abcd2345"
    private val sockets=CopyOnWriteArrayList<WebSocket>()
    private val posts=CopyOnWriteArrayList<JSONObject>()
    private val moves=CopyOnWriteArrayList<JSONObject>()
    private val arrivals=CopyOnWriteArrayList<JSONObject>()
    private val early=AtomicInteger()
    private var host=""
    private var reverse=false
    private var cardless=false
    private val invitation get()=if(reverse)obj("mode" to "invite","scene" to "day","code" to second)
        else obj("mode" to "invite","variant" to "baseball","scene" to "ballpark","code" to second)
    private val old=object:WebSocketListener() {
        @Synchronized override fun onMessage(ws:WebSocket,text:String) {
            val f=JSONObject(text)
            when(f.str("t")) {
                "join" -> {
                    if(sockets.isEmpty())host=f.str("member")
                    sockets+=ws
                    val doc=if(reverse)obj("variant" to "baseball","settings" to obj("scene" to "ballpark"),
                        "teams" to obj("A" to JSONArray().put(f.str("member")))) else obj()
                    ws.send(obj("t" to "joined","host" to host,"doc" to doc,"s" to 1,"v" to 0,
                        "members" to JSONArray()).toString())
                }
                "move" -> {
                    moves+=f
                    if(!reverse && moves.size==1) {
                        ws.send(obj("t" to "error","id" to f.str("id"),"code" to "variant","re" to "move").toString())
                        return
                    }
                    for(i in 1..3) {
                        val event=obj("t" to "move","m" to host,"to" to if(i==3 && !reverse)JSONObject.NULL else second)
                        if(i!=3 && !reverse)event.put("variant","baseball")
                        sockets[i].send(event.toString())
                    }
                    ws.send(obj("t" to "ok","id" to f.str("id"),"re" to "move","moved" to 2,"stayed" to 1).toString())
                }
            }
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(1000,null)}
    }
    private val arrived=object:WebSocketListener() {
        override fun onMessage(ws:WebSocket,text:String) {
            val f=JSONObject(text)
            if(f.str("t")!="join")return
            if(!reverse && f.str("role")=="observer" && early.incrementAndGet()==1) {
                ws.send("""{"t":"error","code":"no-pitch","re":"join"}""")
                return
            }
            arrivals+=f
            val teams=if(f.str("role")=="observer")obj() else obj("A" to JSONArray().put(f.str("member")))
            ws.send(obj("t" to "joined","members" to JSONArray(),"s" to 1,"v" to 0,
                "host" to "player","doc" to if(reverse)obj() else obj("variant" to "baseball","teams" to teams,
                    "settings" to obj("scene" to "ballpark"))).toString())
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(1000,null)}
    }

    @Test fun hostMovesAfterConsentAndObserversStayObservers()=exercise()
    @Test fun returnToKubbKeepsThreePlayersInTheOrdinaryLobby() {
        reverse=true
        exercise()
    }

    /** The host picks where to go, is asked for a card, and saving it goes on to there. */
    @Test fun aHostWithoutACardStillTakesEveryone() {
        reverse=true;cardless=true
        exercise()
    }

    private fun exercise() {
        val root=Files.createTempDirectory("switch-pitches").toFile()
        val server=MockWebServer()
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request:RecordedRequest):MockResponse=when(request.path) {
                "/api/pitches" -> {
                    posts+=JSONObject(request.body.readUtf8())
                    val record=if(!reverse && posts.size==1)JSONObject(invitation.toString()).put("scene","forge") else invitation
                    MockResponse().setBody(obj("pitch" to record).toString())
                }
                "/api/pitch/$second?variant=any" -> MockResponse().setBody(obj("pitch" to invitation).toString())
                "/api/account/card" -> MockResponse().setBody(obj("account" to obj("id" to "actor-0","card" to JSONObject(request.body.readUtf8()))).toString())
                "/api/account/card-token" -> MockResponse().setBody("""{"card":"local-card"}""")
                "/ws?pitch=$first" -> MockResponse().withWebSocketUpgrade(old)
                "/ws?pitch=$second" -> MockResponse().withWebSocketUpgrade(arrived)
                else -> MockResponse().setBody("{}")
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val endpoints=Endpoints(http,http.replace("http","ws"),http,true)
        try {
            runBlocking(Dispatchers.Main) {
                val games=mutableListOf<Game>()
                suspend fun waitUntil(done:()->Boolean) {
                    withTimeout(10000) {while(!done())delay(15)}
                }
                try {
                    for(i in 0..3) {
                        val credentials=object:Credentials {
                            override fun read(key:String)=if(key=="account")"tw_session=local-$i" else null
                            override fun put(key:String,value:String?)=Unit
                        }
                        val dir=root.resolve("actor-$i").apply {mkdirs()}
                        // a paused mode is not offered
                        PublicModes(dir).update(obj("engine" to "4.1","disabled" to JSONArray(listOf("power"))))
                        val g=Game(dir,endpoints,localCredentials=credentials)
                        games+=g
                        // a guest stays when the others go to a mode
                        g.setAccount(if(!reverse && i==3)null else obj("id" to "actor-$i","card" to obj("name" to listOf("Rapid Redwood","Early Elder","Kind Kapok","Calm Cedar")[i])))
                        g.join(first,watch=i==2,invite=if(reverse)ModePitch(g.accountId,KubbMode.BASEBALL) else null)
                        waitUntil {g.pitch?.live==true}
                    }
                    val a=games.first()
                    val source=assertNotNull(a.pitch)
                    if(reverse) {
                        if(cardless) {
                            a.setAccount(obj("id" to "actor-0"))
                            a.takeEveryone(source,KubbMode.KUBB)
                            assertEquals(Page.EDIT,a.page)
                            assertTrue(posts.isEmpty())
                            a.saveCard("Rapid Redwood","day-king")
                        } else assertEquals(second,a.moveEveryone(KubbMode.KUBB))
                        waitUntil {games.all {it.pitch?.code==second && it.pitch?.live==true}}
                        assertTrue(games.all {it.page==Page.LOBBY && it.pitch!!.invite==null && it.pitch!!.n==0})
                        assertTrue(moves.single().isNull("variant"))
                        assertEquals(setOf("mode","scene"),posts.single().keySet())
                        assertEquals(3,arrivals.count {it.str("role")=="player"})
                        assertTrue(games[2].pitch!!.observer)
                        return@runBlocking
                    }
                    val target=KubbMode.BASEBALL
                    assertEquals(listOf(target,KubbMode.SPEED),a.transferChoices(source))
                    source.doc.put("house",obj("level" to "club"))
                    assertNull(a.moveEveryone(target))
                    source.doc.remove("house")
                    for(candidate in listOf(KubbMode.KUBB,KubbMode.MANY,KubbMode.POWER))
                        assertNull(a.moveEveryone(candidate))
                    for(other in games.drop(1))assertNull(other.moveEveryone(target))
                    assertTrue(posts.isEmpty())
                    assertNull(a.moveEveryone(target)) // inconsistent creation record
                    assertTrue(moves.isEmpty())
                    assertNull(a.moveEveryone(target)) // refusal from the original pitch
                    assertTrue(games.all {it.pitch?.code==first && it.pitch?.live==true})
                    assertEquals(second,a.moveEveryone(target))
                    waitUntil {games.take(3).all {it.pitch?.code==second && it.pitch?.live==true}}
                    assertEquals(2,early.get())
                    assertEquals(2,arrivals.count {it.str("role")=="player"})
                    assertEquals(1,arrivals.count {it.str("role")=="observer" && !it.optBoolean("create")})
                    assertTrue(arrivals.all {it.optInt("moves")==1 && it.str("variant")=="baseball" && it.str("card")=="local-card"})
                    assertTrue(moves.all {it.str("to")==second && it.str("variant")=="baseball"})
                    assertTrue(posts.all {it.keySet()==setOf("mode","variant") && it.str("mode")=="invite"})
                    assertTrue(games[2].pitch!!.observer)
                    assertEquals(first,games.last().pitch?.code)
                    assertEquals("The others went to play something else",games.last().toast)
                } finally {games.forEach {it.close()}}
            }
        } finally {server.shutdown();root.deleteRecursively()}
    }
}
