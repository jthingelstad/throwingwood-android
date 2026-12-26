package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class ModeLedgerTest {
    private val id="1".repeat(32)
    // Static definitions from web ba90860c src/badges/mode-badges.json, tests only.
    // The app names and shows only groups and gains returned by this account's API.
    private fun book():JSONObject {
        val data=JSONObject(javaClass.getResource("/mode-badges.json")!!.readText())
        for(b in data.items("badges")) {
            b.put("icon","/art/modes/${b.str("id")}-{level}-{size}.png")
            if(b.str("id")=="onYourMarks")b.put("count",1).put("level","beginner").put("earned",obj("beginner" to 1))
        }
        return data
    }
    private fun row()=obj("id" to id,"variant" to "speed","over" to true,"chips" to 3,"checked" to true,
        "badges" to JSONArray().put(obj("id" to "onYourMarks","level" to "beginner")))

    @Test fun privateGroupsAndNewLevels() {
        val list=book()
        val all=list.items("badges")
        val access=setOf("speed","baseball","power")
        assertEquals(26,all.size)
        assertEquals(5,ModeLedger.groups(list,access).size)
        assertEquals(listOf("kingrace","many","across"),ModeLedger.groups(list,setOf("speed")).map {it.str("id")})
        assertTrue(ModeLedger.groups(list,emptySet()).isEmpty())
        assertTrue(ModeLedger.awards(row(),list,setOf("baseball")).isEmpty())
        assertEquals("On your marks",ModeLedger.awards(row(),list,access).single().first.str("name"))
        assertTrue(ModeLedger.awards(row().put("checked",false),list,access).isEmpty())
        for(b in all) {
            for(k in listOf("name","words"))assertTrue(Phrases.has(b.str(k)),b.str(k))
            for(level in ranks)assertEquals("art/modes/${b.str("id")}-$level-256.png",ModeLedger.icon(b,level))
        }
        assertNull(ModeLedger.icon(all.first().put("icon","/art/badges/arbitrary.png"),"club"))
        assertNull(ModeLedger.icon(all.first(),"../pro"))
    }

    @Test fun ledgerMatchesExactGameBeforeAndAfterVerification()=runBlocking {
        val key=ModeLedger.Key(KubbMode.SPEED,id=id)
        assertFalse(key.matches(row().put("game","many")))
        assertFalse(key.matches(row().put("id","2".repeat(32))))
        val room=ModeLedger.Key(KubbMode.POWER,code="abcdefgh",n=2)
        val game=obj("variant" to "power","pitch" to obj("code" to "abcdefgh"),"n" to 2,"over" to true)
        assertTrue(room.matches(game))
        assertFalse(room.matches(game.put("n",1)))
        assertEquals(ModeLedger.Status.WAITING,ModeLedger.status(row().put("checked",JSONObject.NULL)))
        assertEquals(ModeLedger.Status.OLD,ModeLedger.status(row().put("old",true)))
        assertEquals(ModeLedger.Status.REFUSED,ModeLedger.status(row().put("checked",false)))
        assertEquals(ModeLedger.Status.COUNTING_BADGES,ModeLedger.status(row().put("badges",JSONObject.NULL)))
        assertEquals(ModeLedger.Status.DONE,ModeLedger.status(row().put("badges",JSONArray()).put("chips",0)))
        val states=mutableListOf<ModeLedger.Status>()
        var i=0
        ModeLedger.follow(key,{url->
            when(++i) {
                1 -> obj("games" to JSONArray().put(row().put("checked",JSONObject.NULL)))
                2 -> obj("games" to JSONArray().put(row().put("game","many")),"next" to "next+page")
                3 -> {
                    assertEquals("account/games?variant=speed&cursor=next%2Bpage",url)
                    obj("games" to JSONArray().put(row().put("badges",JSONObject.NULL)))
                }
                else -> obj("games" to JSONArray().put(row()))
            }
        },{true},listOf(0,0)) {states+=ModeLedger.status(it)}
        assertEquals(listOf(ModeLedger.Status.COUNTING_BADGES,ModeLedger.Status.DONE),states)
        var active=true
        ModeLedger.follow(key,{active=false;obj("games" to JSONArray().put(row()))},{active},listOf(0)) {
            fail("Stale response after sign-out")
        }
    }

    @Test fun aGuestsGameWaitsForASignInAndSoloWaitsForTheServer() {
        val root=Files.createTempDirectory("mode-ledger").toFile()
        val server=MockWebServer()
        val calls=CopyOnWriteArrayList<String>()
        val uploads=CopyOnWriteArrayList<JSONObject>()
        val settings=obj("schema" to 1,"social" to obj("badges" to true,"chips" to true))
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request:RecordedRequest):MockResponse {
                val path=request.path.orEmpty()
                calls+=path
                val body=when(path) {
                    "/api/game" -> {
                        uploads+=JSONObject(request.body.readUtf8())
                        obj("ok" to true,"id" to id)
                    }
                    "/versions.json" -> settings
                    "/api/account/games?variant=speed" -> obj("games" to JSONArray().put(row()))
                    "/api/account/badges?variant=any" -> book()
                    else -> obj()
                }
                return MockResponse().setBody(body.toString())
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val url="http://127.0.0.1:${server.port}"
        val credentials=object:Credentials {
            // no session: it is a guest who plays first
            override fun read(key:String):String?=null
            override fun put(key:String,value:String?)=Unit
        }
        try {
            Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
            assertTrue(PublicModes(root).update(obj("engine" to "4.1","public" to JSONArray(listOf("speed")),
                "disabled" to JSONArray(),"beta" to JSONArray(listOf("power")))))
            runBlocking(Dispatchers.Main) {
                Game(root,Endpoints(url,url.replace("http","ws"),url,true),localCredentials=credentials).use {g->
                    fun race() {
                        g.startMode(KubbMode.SPEED)
                        val s=g.session
                        s.tick(1.0)
                        var n=0
                        while(s.kind!="over" && n++<180) {
                            s.tick(5.0)
                            if(!s.ready)continue
                            val t=10.0*n
                            val dial=s.state.child("dial").getJSONObject("timing")
                            val power=t+dial.num("back")/dial.num("descent")
                            s.tap(t);s.tap(power);s.tap(power+(dial.num("back")+dial.num("stop"))/dial.num("sweep"))
                        }
                        assertEquals(Page.END,g.page)
                    }
                    race()
                    assertTrue(uploads.isEmpty())
                    g.home()
                    g.setAccount(obj("id" to "tester","language" to "de"))
                    race()
                    val scene=ImageComposeScene(1060,765,Density(1f)){DesktopUI(g)}
                    try {
                        var time=System.nanoTime()
                        withTimeout(15000) {
                            while("/api/account/badges?variant=any" !in calls) {
                                scene.render(time.also {time+=100_000_000}).close()
                                delay(30)
                            }
                        }
                        repeat(6) {scene.render(time.also {time+=100_000_000}).close();delay(30)}
                        scene.render(time).use {frame->File("build/review/modes","de-verified.png").apply {
                            parentFile.mkdirs()
                            writeBytes(frame.encodeToData()!!.bytes)
                        }}
                    } finally {scene.close()}
                    // the guest's went with the sign-in (web 4.0), then the player's own: each once
                    assertEquals(listOf("tester","tester"),uploads.map {it.str("forAccount")})
                    assertEquals(2,uploads.map {it.child("g").str("start")}.toSet().size)
                    val saved=Checkpoints(root,"history-SPEED-"+"tester".encodeToByteArray().sha()).read()
                    assertEquals(listOf(id,id),saved.items("games").map {it.str("modeGameId")})
                    val guests=Checkpoints(root,"history-SPEED-"+"".encodeToByteArray().sha()).read()
                    assertTrue(guests.items("games").isEmpty())
                    assertTrue(calls.contains("/api/account/games?variant=speed"))
                }
            }
        } finally {server.shutdown();root.deleteRecursively()}
    }
}
