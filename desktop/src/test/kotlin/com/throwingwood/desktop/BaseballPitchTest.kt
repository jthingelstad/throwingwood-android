package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.awt.Canvas
import java.awt.event.MouseEvent
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.stamp
import kotlinx.coroutines.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class BaseballPitchTest {
    private suspend fun picture(game:Game,name:String,clicks:List<Offset> = emptyList(),afterOpen:suspend ()->Unit={}) {
        val scene=ImageComposeScene(1120,760,Density(1f)) { DesktopUI(game) }
        var time=System.nanoTime()
        try {
            repeat(5) { i ->
                if(i==2)afterOpen()
                time+=100_000_000
                scene.render(time).use { image ->
                    if(i==4) java.io.File("build/review/baseball-pitch","$name.png").apply {
                        parentFile.mkdirs()
                        writeBytes(image.encodeToData()!!.bytes)
                        if(game.page==Page.LOBBY || game.page==Page.END)assertModeGround(this,KubbMode.BASEBALL)
                    }
                }
            }
            for(point in clicks) {
                val event=MouseEvent(Canvas(),MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),
                    MouseEvent.BUTTON1_DOWN_MASK,point.x.toInt(),point.y.toInt(),1,false,MouseEvent.BUTTON1)
                scene.sendPointerEvent(PointerEventType.Press,point,type=PointerType.Mouse,
                    button=PointerButton.Primary,nativeEvent=event)
                scene.sendPointerEvent(PointerEventType.Release,point,type=PointerType.Mouse,button=PointerButton.Primary)
                time+=100_000_000
                scene.render(time).close()
            }
        } finally {scene.close()}
    }

    @Test fun modeBoundariesAndLinkParsing() {
        assertEquals("abcdefgh", invitationCode("  ABCDEFGH "))
        assertEquals("abcdefgh", invitationCode("http://127.0.0.1:4322/p/abcdefgh?variant=baseball"))
        assertEquals("abcdefgh",invitationCode("/p/abcdefgh?variant=speed"))
        assertNull(invitationCode("/p/abcdefgh?variant=speed&game=many"))
        assertNull(invitationCode("../x?abcdefgh"))
        val setup=obj("variant" to "baseball","scene" to "ballpark","togoBlind" to true,"variantRev" to 4)
        assertTrue(KubbMode.BASEBALL.validSetup(setup)) // six is implicit
        for(n in listOf(5,6,7,8,9,10,"8",6.7)) {
            assertEquals(n is Int && n in 6..9,KubbMode.BASEBALL.validSetup(setup.put("variantOptions",obj("innings" to n))))
        }
        setup.remove("variantOptions")
        for((key,value) in listOf("variant" to "power","scene" to "day","variantRev" to 2,
            "variantRev" to 3,"game" to "unknown","variantOptions" to obj("future" to true),"togoBlind" to false))
            assertFalse(KubbMode.BASEBALL.validSetup(JSONObject(setup.toString()).put(key,value)),key)
        val started=listOf("options","variant").map {assertNotNull(ModePitch.startRefused(it))}
        assertEquals(ModePitch.PAUSED,started.last())
        assertEquals("",ModePitch.startRefused("away")) // the lobby shows who is there; never the bare code
        assertNull(ModePitch.startRefused("stale"))
        assertTrue(started.first().startsWith("Update the app")) // an app has nothing to reload
        for(key in listOf(ModePitch.SIGN_IN,ModePitch.NO_CARD,ModePitch.UPDATE)+started)for(language in LanguagePreference.choices.filter {it!="en"})
            assertNotEquals(key,Phrases(language)(key))
    }

    @Test fun sealedLinksStillResolveWithoutAPitchRecord() {
        val dir=Files.createTempDirectory("sealed-link").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val endpoints=Endpoints(http,http.replace("http","ws"),http,true)
        val code="abcdefgh"
        fun missing()=MockResponse().setResponseCode(404).setBody("""{"error":"no-pitch"}""")
        server.enqueue(missing())
        server.enqueue(MockResponse().setBody("""{"sealed":true,"replay":{"start":"solo"}}"""))
        server.enqueue(missing())
        server.enqueue(MockResponse().setResponseCode(403))
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir,endpoints,carried=EngineCatalog()).use {g->
                    val result=assertIs<SharedLink.Replay>(g.stagedLink(code,requiresBaseball=false))
                    assertEquals("solo",result.data.str("start"))
                    assertEquals("/api/pitch/$code?variant=any",server.takeRequest().path)
                    assertEquals("/api/replay?pitch=$code",server.takeRequest().path)
                    assertEquals(404,assertFailsWith<Refusal> { g.stagedLink(code,requiresBaseball=true) }.status)
                    assertEquals(403,assertFailsWith<Refusal> { g.stagedLink(code,requiresBaseball=false) }.status)
                    assertEquals(4,server.requestCount)
                    repeat(2){ server.takeRequest() }
                    server.enqueue(MockResponse().setBody("""{"variant":"speed","replay":null}"""))
                    assertEquals("speed",g.api.replay(code,7,"speed").str("variant"))
                    assertEquals("/api/replay?pitch=$code&n=7&variant=speed",server.takeRequest().path)
                    assertFailsWith<IllegalArgumentException> {g.api.replay(code,7,"speed&variant=any")}
                }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }

    @Test fun aModesPitchIsFoundByItsTag() {
        val dir=Files.createTempDirectory("mode-tag").toFile()
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        server.enqueue(MockResponse().setBody("""{"kind":"pitch","tag":"PLAY2345","pitch":{"variant":"power","scene":"forge","mode":"invite"}}"""))
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir,Endpoints(http,http.replace("http","ws"),http,true),carried=EngineCatalog()).use {g->
                    assertEquals("power",g.tagRecord("PLAY2345").child("pitch").str("variant"))
                    val asked=server.takeRequest()
                    assertEquals("/api/tag/PLAY2345?variant=any",asked.path)
                    assertEquals("4.1",asked.getHeader("x-throwing-wood-modes"))
                }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }

    @Test fun invitesNameTheModeAsTheMenuDoes() {
        val dir=Files.createTempDirectory("mode-invite").toFile()
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir,Endpoints("http://127.0.0.1:9","ws://127.0.0.1:9","http://127.0.0.1:9",true),carried=EngineCatalog()).use {g->
                    g.setAccount(obj("id" to "a","card" to obj("name" to "Rapid Redwood")))
                    g.join("abcdefgh",invite=ModePitch("a",KubbMode.POWER))
                    assertTrue("Power Kubb · Beta" in g.baseballInvite("abcdefgh"),g.baseballInvite("abcdefgh"))
                    g.join("abcdefgh",invite=ModePitch("a",KubbMode.SPEED))
                    assertTrue("King Race" in g.baseballInvite("abcdefgh"))
                }
            }
        } finally { dir.deleteRecursively() }
    }

    /** The words come from the refusal's code and why, never from the server's English. */
    @Test fun aRefusedJoinSaysWhy() {
        val dir=Files.createTempDirectory("mode-refused").toFile()
        PublicModes(dir).update(obj("engine" to "4.1","disabled" to JSONArray(listOf("power"))))
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val why=java.util.concurrent.atomic.AtomicReference("")
        val socket=object:WebSocketListener() {
            override fun onMessage(webSocket:WebSocket,text:String) {
                if(JSONObject(text).str("t")=="join")webSocket.send(obj("t" to "error","re" to "join","code" to "variant",
                    "why" to why.get(),"variant" to "power","message" to "The server's English.").toString())
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        server.dispatcher=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest)=when(request.path) {
                "/api/account/card-token" -> MockResponse().setBody("""{"card":"local"}""")
                "/ws?pitch=abcdefgh" -> MockResponse().withWebSocketUpgrade(socket)
                else -> MockResponse().setBody("{}")
            }
        }
        val credentials=object:Credentials {
            override fun read(key:String)=if(key=="account")"tw_session=local" else null
            override fun put(key:String,value:String?)=Unit
        }
        try {
            runBlocking(Dispatchers.Main) {
                Game(dir,Endpoints(http,http.replace("http","ws"),http,true),carried=EngineCatalog(),localCredentials=credentials).use {g->
                    g.setAccount(obj("id" to "a","card" to obj("name" to "Rapid Redwood")))
                    // paused: no new pitch, and a link still asks the pitch server, which knows the seats
                    val record=obj("code" to "abcdefgh","variant" to "power","scene" to "forge","mode" to "invite")
                    g.enterBaseball(record,make=true,mode=KubbMode.POWER)
                    assertEquals(ModePitch.PAUSED,g.error)
                    assertNull(g.pitch)
                    g.error=""
                    for((reason,words) in listOf("account" to ModePitch.PAUSED,"card" to ModePitch.NO_CARD,"other" to ModePitch.UPDATE)) {
                        why.set(reason)
                        g.enterBaseball(record,mode=KubbMode.POWER)
                        withTimeout(10000) {while(g.pitch?.stopped!=true)delay(15)}
                        assertEquals(words,g.pitch!!.status,reason)
                    }
                }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }

    /** No match logic in the relay. The host builds the start and three isolated
     * engines independently verify every action against the sender's hash. */
    @Test fun seatObserveThrowAndRematch() {
        val dir=Files.createTempDirectory("baseball-pitch").toFile()
        val paused=java.util.concurrent.atomic.AtomicReference<String?>(null)
        val server=MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val endpoints=Endpoints(http,http.replace("http","ws"),http,true)
        val code="abcdefgh"
        val record=obj("variant" to "baseball","code" to code,"mode" to "invite","scene" to "ballpark")
        val posts=java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        val joins=java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        val starts=java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        val refusals=java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        val joinGate=java.util.concurrent.CountDownLatch(1)
        val sockets=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        var clock=0
        var doc=obj("variant" to "baseball","settings" to obj("scene" to "ballpark"))
        val handler=object:WebSocketListener() {
            @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
                val frame=JSONObject(text)
                when(val type=frame.str("t")) {
                    "join" -> {
                        if(joins.isEmpty())joinGate.await(20,java.util.concurrent.TimeUnit.SECONDS)
                        joins.add(frame)
                        val member=frame.str("member")
                        val entry=obj("id" to member,"role" to frame.str("role"),"me" to frame.child("me"),"connected" to true)
                        members.put(entry)
                        val update=obj("t" to "member","member" to entry,"s" to ++clock)
                        sockets.keys.forEach {it.send(update.toString())}
                        sockets[webSocket]=member
                        webSocket.send(obj("t" to "joined","you" to member,"key" to "local",
                            "host" to sockets.values.first(),"doc" to doc,"s" to clock,"v" to clock,
                            "members" to members).toString())
                    }
                    "emote" -> {
                        for(ws in sockets.keys)if(ws!==webSocket)
                            ws.send(frame.put("m",sockets.getValue(webSocket)).toString())
                    }
                    "start","set","act" -> {
                        if(type=="start")refusals.poll()?.let {
                            webSocket.send(it.put("t","error").put("re","start").put("id",frame.str("id")).toString())
                            return
                        }
                        if(type=="start")starts.add(frame)
                        if(frame.has("doc"))doc=frame.getJSONObject("doc")
                        clock++
                        for(ws in sockets.keys) {
                            val out=if(ws===webSocket)obj("t" to "ok","id" to frame.str("id"))
                                else JSONObject(text).put("t",if(type=="set")"doc" else type).put("m",sockets.getValue(webSocket))
                            ws.send(out.put("s",clock).put("v",clock).toString())
                        }
                    }
                }
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
        }
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(request:RecordedRequest):MockResponse=when(request.path) {
                "/versions.json" -> MockResponse().setBody("""{"schema":1,"social":{"badges":true,"emotes":true}}""")
                "/api/account/emotes" -> MockResponse().setBody("""{"owned":["wave-1","wave-2"],"fav":["wave-2"]}""")
                "/art/emotes/catalog.json" -> MockResponse().setBody(obj("schemaVersion" to 1,
                    "catalogRevision" to "sample","emotes" to JSONArray((1..2).map {
                        obj("id" to "wave-$it","n" to it,"tier" to "club","defaultAvailable" to false,
                            "name" to "Wave $it","asset" to "$it.png","still" to "still-$it.png",
                            "byteLength" to 100,"sha256" to "a".repeat(64),"revision" to "a")
                    })).toString())
                "/api/pitches" -> {
                    posts.add(JSONObject(request.body.readUtf8()))
                    MockResponse().setBody(obj("pitch" to record).toString())
                }
                "/api/modes" -> MockResponse().setBody(obj("engine" to "4.1","disabled" to JSONArray(listOfNotNull(paused.get()))).toString())
                "/api/pitch/$code?variant=any" -> MockResponse().setBody(obj("pitch" to record).toString())
                "/api/account/card-token" -> MockResponse().setBody(obj("card" to "local").toString())
                "/ws?pitch=$code" -> MockResponse().withWebSocketUpgrade(handler)
                else -> MockResponse().setBody("{}")
            }
        }
        fun game(id:String):Game {
            val credentials=object:Credentials {
                private val values=mutableMapOf<String,String?>("account" to "tw_session=$id")
                @Synchronized override fun read(key:String)=values[key]
                @Synchronized override fun put(key:String,value:String?){values[key]=value}
            }
            // they have finished a game, so the modes are open
            Checkpoints(dir.resolve(id),"hand-progress").save(obj("returning" to true))
            return Game(dir.resolve(id),endpoints,carried=EngineCatalog(),
                localCredentials=credentials).apply {
                setAccount(obj("id" to id,"card" to obj("name" to mapOf("a" to "Rapid Redwood","b" to "Early Elder").getOrDefault(id,"Kind Kapok"))))
            }
        }
        try {
            runBlocking(Dispatchers.Main) {
                val a=game("a")
                val b=game("b")
                val fan=game("fan")
                val games=listOf(a,b,fan)
                suspend fun until(label:String,done:()->Boolean) {
                    repeat(900) {
                        games.forEach { if(it.session.busy)it.session.tick(0.1) }
                        if(done())return
                        delay(7)
                    }
                    error(label+" "+games.joinToString{"${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}"})
                }
                fun agree() {
                    assertEquals(1,games.map {it.session.engine.call("hash").str("hash")}.toSet().size)
                    assertEquals(1,games.map {it.pitch!!.seq}.toSet().size)
                    assertFalse(fan.pitch!!.canWrite)
                    assertFalse(fan.session.local)
                }
                try {
                    paused.set("baseball")
                    a.refreshModes()
                    until("paused") {!a.modeAccess(KubbMode.BASEBALL)}
                    for((account,words) in listOf(null to ModePitch.SIGN_IN,obj("id" to "a","card" to obj("name" to "Rapid Redwood")) to ModePitch.PAUSED)) {
                        a.setAccount(account)
                        a.createBaseballPitch(9)
                        assertEquals(words,a.error)
                        assertNull(a.pitch)
                        a.error=""
                    }
                    paused.set(null)
                    a.refreshModes()
                    until("open again") {a.modeAccess(KubbMode.BASEBALL)}
                    a.pick(HomeMode.BASEBALL)
                    // At 1120x760, click Home's Play a friend, nine innings and Invite.
                    picture(a,"solo-and-friend",listOf(Offset(900f,620f)))
                    assertEquals(Page.BASEBALL_PITCH,a.page)
                    picture(a,"invitation",listOf(Offset(722f,315f),Offset(560f,377f)))
                    assertEquals(Page.BOARD,a.page)
                    assertTrue(a.session.guided && a.session.lesson)
                    assertNull(a.pitch)
                    assertTrue(posts.isEmpty())
                    picture(a,"teach-host")
                    val start=System.nanoTime()*1e-9-3.0
                    a.pressed(start);a.pressed(start+2.5);a.pressed(start+3.7)
                    until("guided") {!a.session.busy}
                    picture(a,"teach-live")
                    assertTrue(a.session.lesson && !a.session.guided)
                    assertTrue(posts.isEmpty())
                    a.pressed(12.0);a.pressed(13.924);a.pressed(14.524)
                    until("live") {!a.session.busy}
                    picture(a,"teach-end")
                    until("connecting") {a.page==Page.LOBBY}
                    // Keep the same composition from Connecting through the
                    // invitation. A fresh scene would hide stale lobby controls.
                    picture(a,"waiting",listOf(Offset(610f,283f))) {
                        joinGate.countDown()
                        until("seat") {a.pitch?.canWrite==true && a.pitch!!.doc.child("variantOptions").optInt("innings")==9}
                    }
                    until("choose eight") {a.pitch!!.live && a.pitch!!.doc.child("variantOptions").optInt("innings")==8}
                    picture(a,"change-innings",listOf(Offset(710f,283f)))
                    until("restore nine") {a.pitch!!.live && a.pitch!!.doc.child("variantOptions").optInt("innings")==9}
                    assertEquals(setOf("mode","variant"),posts.single().keySet())
                    assertEquals("baseball",posts.single().str("variant"))
                    assertEquals("invite",posts.single().str("mode"))
                    fan.language.deviceChanged(listOf("de"))
                    fan.openInvitation(code,watch=true)
                    until("watch") {fan.pitch?.live==true}
                    assertTrue(starts.isEmpty())
                    b.language.deviceChanged(listOf("sv"))
                    refusals.add(obj("code" to "variant","why" to "account","message" to "The server's English."))
                    refusals.add(obj("code" to "options","options" to JSONArray(listOf("later")),"message" to "The server's English."))
                    refusals.add(obj("code" to "away","message" to "The server's English."))
                    b.openInvitation(code)
                    for(refused in listOf("variant","options","away")) {
                        until("refused $refused") {a.pitch!!.status==ModePitch.startRefused(refused)}
                        assertEquals(Page.LOBBY,a.page)
                        assertTrue(a.pitch!!.live && !a.pitch!!.stopped && a.pitch!!.n==0)
                        a.pitch!!.start(stamp())
                    }
                    until("start") {games.all {it.page==Page.BOARD && it.pitch?.live==true}}
                    assertEquals("",a.pitch!!.status)
                    assertFalse(games.any {it.session.lesson})
                    assertEquals("A",a.pitch!!.playingSide)
                    assertEquals("B",b.pitch!!.playingSide)
                    assertNull(fan.pitch!!.playingSide)
                    assertEquals(3,joins.size)
                    for(hello in joins) {
                        assertEquals("local",hello.str("card"))
                        assertEquals(3,hello.optInt("rev"))
                        assertEquals(1,hello.optInt("moves"))
                        assertEquals(1,hello.optInt("emotes"))
                        assertEquals("baseball",hello.str("variant"))
                        assertEquals(hello.str("role")=="player",hello.optBoolean("create"))
                        assertEquals("4.1.3+engines",hello.child("me").str("engine"))
                    }
                    assertEquals("4.1.3",starts.single().child("meta").str("version"))
                    agree()
                    picture(a,"opening")
                    picture(b,"second")
                    assertNull(a.moveEveryone(KubbMode.KUBB)) // neither lobby nor final
                    assertEquals(1,posts.size)
                    until("picker contents") {games.all {it.showEmotes && it.known.size==2 && "wave-1" in it.owned}}
                    for(player in listOf(a,fan)) {
                        picture(player,if(player===fan)"watch" else "player",listOf(Offset(66f,380f)))
                        assertEquals(Page.PICK,player.page)
                        val pages=PitchSocial.pickerPages(player.known.map {it.str("id")},player.favorites,player.owned)
                        assertEquals(listOf(listOf("wave-2"),listOf("wave-1")),pages)
                        player.back()
                    }
                    a.sendEmote("wave-2")
                    until("player reaction") {fan.bubble?.id=="wave-2" && b.bubble?.role=="opponent"}
                    fan.sendEmote("wave-1")
                    until("watcher reaction") {games.all {it.bubble?.role=="spectator" && it.bubble?.id=="wave-1"}}
                    agree()
                    var clock=10.0
                    suspend fun lag() {
                        assertEquals(0,a.pitch!!.seq)
                        // A legal throw-off may tie. Play the next round as
                        // well, with deliberately distinct timings on the two sides.
                        for(round in 0..3) {
                          val before=games.first().pitch!!.seq
                          repeat(2) {
                            until("lag") {games.any {it.session.ready}}
                            val player=games.first {it.session.ready}
                            val dial=player.session.state.child("dial").child("timing")
                            val back=dial.num("back")
                            val stop=if(it==0)dial.num("stop") else 5.0+round*2.0
                            val power=clock+back/dial.num("descent")
                            player.pressed(clock)
                            player.pressed(power)
                            player.pressed(power+(back+stop)/dial.num("sweep"))
                            clock+=10.0
                            until("commit") {games.all {g->g.pitch!!.seq>before+it && !g.session.busy}}
                          }
                          until("reveal") {games.all {it.pitch!!.seq>=before+4 && it.pitch!!.live && !it.session.busy}}
                          agree()
                          if(games.all {it.session.kind=="variant"})return
                          assertTrue(games.all {it.session.kind=="togo"})
                        }
                        fail("opening remained tied")
                    }
                    lag()
                    picture(games.single {it.session.local},"order")
                    games.single {it.session.local}.session.act(obj("type" to "variant","act" to "choose","bat" to "last"))
                    until("order") {games.all {it.pitch!!.live && !it.session.busy && it.session.kind=="throw"}}
                    agree()
                    val actor=games.single {it.session.local}
                    picture(actor,"batting")
                    assertTrue(actor.session.usesHand)
                    actor.resign()
                    until("finish") {games.all {it.page==Page.END && it.pitch!!.live}}
                    agree()
                    picture(fan,"final")
                    assertEquals(listOf(KubbMode.KUBB,KubbMode.POWER,KubbMode.SPEED),a.transferChoices(a.pitch!!))
                    assertTrue(b.transferChoices(b.pitch!!).isEmpty())
                    assertTrue(fan.transferChoices(fan.pitch!!).isEmpty())
                    fan.baseballAgain()
                    b.baseballAgain()
                    until("again") {games.all {it.page==Page.BOARD && it.pitch!!.n==2}}
                    assertEquals(2,starts.size)
                    assertEquals(9,b.session.need.child("variant").optInt("innings"))
                    agree()
                    lag()
                } finally {joinGate.countDown();games.forEach {it.close()}}
            }
        } finally {server.shutdown();dir.deleteRecursively()}
    }
}
