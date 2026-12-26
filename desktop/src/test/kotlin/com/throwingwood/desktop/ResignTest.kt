package com.throwingwood.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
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

/** Resign on a pitch gives up the player's own side, whoever's turn it is, and never fails silently. */
class ResignTest {
    private val dir=Files.createTempDirectory("resign").toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }

    /** A pitch server with no match logic, that keeps the log and can refuse the next action. */
    private class Relay(private val race:Boolean,private val only:String?=null,ballpark:Boolean=false):WebSocketListener() {
        val sockets=linkedMapOf<WebSocket,String>()
        val members=JSONArray()
        val sent=ConcurrentLinkedQueue<JSONObject>()
        @Volatile var refuse=""
        /** When the side that waits may end the match, ms: the pitch gives it with a state. */
        @Volatile var claim=0L
        /** How many times a line has come in. */
        @Volatile var joins=0
        private var doc=if(race)obj("variant" to "speed","settings" to obj("scene" to "speedway"))
            else if(ballpark)obj("variant" to "baseball","settings" to obj("scene" to "ballpark")) else obj()
        private var host=""
        private var serial=0
        private var seq=0
        private var n=1
        val left=ConcurrentLinkedQueue<String>()
        private var start=obj()
        private var lanes=obj()
        private val counts=obj("A" to 0,"B" to 0)
        private val acts=JSONArray()
        private var hash=""
        private var at=0L
        private fun whole(type:String)=obj("t" to type,"host" to host,"s" to serial,"v" to serial,"members" to members,
            "doc" to doc,"ts" to System.currentTimeMillis()).apply {
            if(start.length()>0 && doc.child("match").has("n") )put("match",obj("n" to n,"seq" to seq,"h" to if(race)JSONObject.NULL else hash,"full" to true,
                "log" to 1,"at" to at,"lanes" to lanes,"k" to counts).apply {if(claim>0)put("claim",claim)})
        }
        @Synchronized fun away(id:String,next:String) {
            host=next
            val gone=members.objects().first {it.str("id")==id}.put("connected",false)
            serial++
            for(ws in sockets.keys)ws.send(obj("t" to "member","host" to host,"member" to gone,"s" to serial).toString())
        }
        @Volatile var pin=""
        @Volatile var pinWait=0L
        @Synchronized override fun onMessage(webSocket:WebSocket,text:String) {
            val p=JSONObject(text)
            val from=sockets[webSocket] ?: p.str("member")
            when(val type=p.str("t")) {
                "join" -> if(pin.isNotEmpty() && p.str("pin")!=pin)
                    webSocket.send(obj("t" to "error","re" to "join","code" to "pin",
                        "why" to if(pinWait>0)"wait" else if(p.str("pin").isEmpty())"needed" else "wrong","retry" to pinWait.takeIf {it>0},
                        "pitch" to obj("name" to null,"scene" to "beach","host" to "Sunny Holly")).toString())
                else {
                    if(sockets.isEmpty())host=from
                    // an app that has only the older engine
                    if(only!=null)p.child("me").put("engine",only).put("engines",JSONArray(listOf(only)))
                    val known=members.objects().find {it.str("id")==from}
                    val entry=known?.put("connected",true) ?: obj("id" to from,"me" to p.child("me"),"connected" to true,"role" to "player").also {members.put(it)}
                    serial++
                    for(ws in sockets.keys)ws.send(obj("t" to "member","host" to host,"member" to entry,"s" to serial).toString())
                    sockets[webSocket]=from
                    joins++
                    webSocket.send(whole("joined").put("you",from).toString())
                    log(webSocket)
                }
                "leave" -> { left.add(from);forget(webSocket) }
                "resync" -> {
                    webSocket.send(whole("state").toString())
                    log(webSocket)
                }
                // a finished race is closed by whoever reports it first
                "end" -> {
                    serial++
                    webSocket.send(obj("t" to "ok","id" to p.str("id"),"s" to serial).toString())
                    for(ws in sockets.keys)if(ws!==webSocket)ws.send(obj("t" to "end","n" to n,"seq" to p.opt("seq"),"h" to p.opt("h"),"s" to serial).toString())
                }
                "start","set","act" -> {
                    if(type=="act") {
                        sent.add(p)
                        if(refuse.isNotEmpty()) {
                            webSocket.send((if(refuse=="rate")obj("t" to "error","code" to "rate","re" to "act")
                                else obj("t" to "refused","why" to refuse,"n" to 1,"seq" to seq,"h" to hash)).put("id",p.str("id")).toString())
                            refuse=""
                            return
                        }
                    }
                    serial++
                    val now=System.currentTimeMillis()
                    if(p.has("doc"))doc=p.getJSONObject("doc")
                    if(type=="start") {
                        n=p.optInt("n",1);seq=0;while(acts.length()>0)acts.remove(0)
                        at=now;lanes=p.child("lanes");hash=p.str("h")
                        start=obj("snap" to p.str("snap"),"h0" to p.str("h"),"meta" to p.child("meta"),"at" to at,"hosts" to JSONArray(listOf(host)))
                    }
                    if(type=="act") {
                        seq++;hash=p.str("h")
                        val lane=p.str("lane")
                        if(lane.isNotEmpty())counts.put(lane,p.getInt("k"))
                        acts.put(obj("a" to p.child("a"),"m" to from,"h" to p.opt("h")).apply {if(lane.isNotEmpty())put("lane",lane)})
                    }
                    for(ws in sockets.keys) {
                        val out=if(ws===webSocket)obj("t" to "ok","id" to p.str("id"))
                            else JSONObject(text).put("t",if(type=="set")"doc" else type)
                                // a claim goes to everybody as the absent player's own
                                .put("m",if(p.optBoolean("claim"))members.objects().first {it.str("id")!=from}.str("id") else from)
                        if(type=="act")out.put("seq",seq)
                        if(type=="start" && race)out.put("lanes",lanes)
                        ws.send(out.put("s",serial).put("v",serial).put("ts",now).toString())
                    }
                }
            }
        }
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { closed(webSocket);webSocket.close(1000,null) }
        /** The match's log, as the pitch sends it after a whole state, from the lobby too. */
        private fun log(ws:WebSocket) {
            if(start.length()>0)ws.send(obj("t" to "log","n" to n,"i" to 0,"of" to 1,"start" to start,"acts" to acts).toString())
        }
        /** A closed socket's member stays, away. */
        @Synchronized private fun closed(ws:WebSocket) {
            val id=sockets.remove(ws) ?: return
            val gone=members.objects().find {it.str("id")==id}?.put("connected",false) ?: return
            tell(obj("t" to "member","member" to gone))
        }
        /** The line of [id] drops. */
        @Synchronized fun cut(id:String) { sockets.entries.first {it.value==id}.key.close(1001,"cut") }
        /** One that left is a member no more. */
        @Synchronized private fun forget(ws:WebSocket) { sockets.remove(ws)?.let(::drop) }
        @Synchronized fun drop(id:String) {
            members.remove(members.objects().indexOfFirst {it.str("id")==id})
            tell(obj("t" to "left","id" to id))
        }
        private fun tell(frame:JSONObject) {
            serial++
            for(ws in sockets.keys)ws.send(frame.put("host",host).put("s",serial).toString())
        }
    }

    /** The account's games in Speed Kubb, as the api lists them. */
    @Volatile private var listed="[]"
    private class Table(val games:List<Game>,val relay:Relay) {
        /** Ticks the boards in [ticking] until [done]. */
        suspend fun until(label:String,ticking:List<Game> = games,done:()->Boolean) {
            repeat(1500) {
                for(g in ticking)if(g.session.busy || g.session.racing)g.session.tick(.1)
                if(done())return
                delay(10)
            }
            error(label+" "+games.joinToString {"${it.page}/${it.pitch?.seq}/${it.pitch?.status}/${it.session.kind}/${it.error}/${it.toast}"}+" "+relay.sent)
        }
        fun resigned()=relay.sent.filter {it.child("a").str("type")=="resign"}.map {it.child("a").str("side")}
    }
    private fun match(race:Boolean=false,only:String?=null,ballpark:Boolean=false,test:suspend Table.()->Unit) {
        val server=MockWebServer()
        val relay=Relay(race,only,ballpark)
        server.dispatcher=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest)=when {
                request.path!!.startsWith("/ws") -> MockResponse().withWebSocketUpgrade(relay)
                request.path=="/api/account/games?variant=speed" -> MockResponse().setBody("""{"games":$listed}""")
                request.path=="/api/account/card-token" -> MockResponse().setBody("""{"card":"local"}""")
                else -> MockResponse().setBody("{}")
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val http="http://127.0.0.1:${server.port}"
        val local=Endpoints(http,http.replace("http","ws"),http,true)
        fun game(id:String):Game {
            val mode=race || ballpark
            val credentials=if(!mode)null else object:Credentials {
                private val values=mutableMapOf<String,String?>("account" to "tw_session=$id")
                @Synchronized override fun read(key:String)=values[key]
                @Synchronized override fun put(key:String,value:String?){values[key]=value}
            }
            Checkpoints(dir.resolve(id),"hand-taught").save(obj("handTaught" to true))
            if(ballpark)Checkpoints(dir.resolve(id),"hand-progress").save(obj("returning" to true))
            return Game(dir.resolve(id),local,localCredentials=credentials).apply {if(mode)setAccount(obj("id" to id))}
        }
        try {
            runBlocking {withContext(Dispatchers.Main) {
                game("a").use {one -> game("b").use {two ->
                    val table=Table(listOf(one,two),relay)
                    with(table) {
                        for(g in games) {
                            g.join("abcdefgh",make=g===one,invite=if(race)ModePitch(g.accountId,KubbMode.SPEED)
                                else if(ballpark)ModePitch(g.accountId,KubbMode.BASEBALL) else null)
                            // the first to arrive is the host
                            until("arrive") {g.pitch?.connected==true}
                            // who has never played says on the welcome that they play
                            if(race && g!==one) {assertTrue(g.welcomed);g.enter()}
                        }
                        // a mode's match starts by itself once both are here
                        if(!race && !ballpark) {
                            until("join") {games.all {it.pitch?.canWrite==true && it.pitch!!.members.length()==2}}
                            for((side,g) in listOf("A" to one,"B" to two)) {
                                g.pitch!!.edit("joinTeam",obj("id" to g.pitch!!.you,"side" to side))
                                until("seat $side") {games.all {it.pitch!!.canWrite && g.pitch!!.you in it.pitch!!.doc.child("teams").strings(side)}}
                            }
                            one.pitch!!.start(stamp())
                        }
                        until("start") {games.all {it.page==Page.BOARD && it.pitch!!.canWrite}}
                        test()
                    }
                } }
            } }
        } finally { server.shutdown() }
    }
    /** The host standing in for a thrower who is away, their turn to throw. */
    private suspend fun Table.standIn():Game {
        until("ready") {games.count {it.session.ready}==1}
        val away=games.first {it.session.ready}
        val host=games.first {it!==away}
        relay.away(away.pitch!!.you,host.pitch!!.you)
        until("standing in") {host.session.ready && host.pitch!!.host==host.pitch!!.you}
        assertNotEquals(host.pitch!!.playingSide,host.session.need.str("side"))
        return host
    }
    private fun throwNow(g:Game) {
        val dial=g.session.state.child("dial")
        val power=(dial.num("powerHi")+dial.num("powerLo"))/2
        val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
        for(time in listOf(10.0,10+power/90,10+power/90+(power+stop)/400))g.press(Press(Control.SPACE,Source.KEYBOARD,time))
    }

    @Test fun aHostStandingInGivesUpTheirOwnSide()=match {
        fun Game.line(language:String="en")=waitingLine(pitch!!,session.need,Phrases(language))
        assertEquals(listOf(null,null),games.map {it.line()},"nobody is away")
        val host=standIn()
        val gone=games.first {it!==host}.name.uppercase()
        assertEquals("$gone IS AWAY. YOU THROW FOR THEM.",host.line())
        assertEquals("$gone IST WEG. DU ÜBERNIMMST: WERFEN.",host.line("de"))
        host.resign()
        until("sent") {resigned().isNotEmpty() && host.pitch!!.canWrite}
        assertEquals(listOf(host.pitch!!.playingSide),resigned())
        assertEquals("",host.toast)
        assertEquals("YOU RESIGNED. THE GAME ENDS ON YOUR TURN.",host.line())
    }
    /** The bands are the thrower's, so the arm moves at their speed: with a 3.3 friend it is the app that sets it. */
    @Test fun anEasyPlayersArmIsEasyInASharedMatch() {
        for(only in listOf(null,"3.3"))match(only=only) {
            until("ready") {games.count {it.session.ready}==1}
            val g=games.first {it.session.ready}
            assertEquals("easy",g.backyard.level)
            assertEquals(only ?: Supported.NEWEST,g.session.engine.minor)
            assertEquals("easy",g.session.stroke.level)
            val dial=g.session.state.child("dial")
            val back=(dial.num("powerLo")+dial.num("powerHi"))/2
            g.press(Press(Control.SPACE,Source.KEYBOARD,10.0))
            assertEquals(-back,g.session.stroke.arm(10+back/54),.01)
        }
    }
    /** Nothing had the focus while they waited, so Space throws and does not open the menu. */
    @Test fun aKeyboardPlayerStandingInThrowsWithSpace()=match {
        until("ready") {games.count {it.session.ready}==1}
        val waiting=games.first {!it.session.ready}
        waiting.controls.source=Source.KEYBOARD
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) {DesktopUI(waiting)}.use {scene ->
            suspend fun draw()=repeat(20) {scene.render(System.nanoTime()).close();delay(20)}
            draw()
            assertNull(waiting.controls.select,"the menu's button took the focus")
            // a player who went to a button themselves is given the throw back too
            waiting.controls.move(Direction.FORWARD)
            draw()
            assertNotNull(waiting.controls.select)
            standIn()
            draw()
            waiting.press(Press(Control.SPACE,Source.KEYBOARD,10.0))
            assertEquals(Page.BOARD,waiting.page)
            assertEquals(TimedThrow.Phase.POWER,waiting.session.stroke.phase)
        }
    }
    /** The board goes back to the pitch's, the player is told, and Resign works again. */
    @Test fun aRefusedResignationSaysSo()=refusedWith("sender")
    /** An `error` in place of `refused`: the same, and its code is not shown. */
    @Test fun aResignationThatErrsSaysSo()=refusedWith("rate")
    private fun refusedWith(why:String)=match {
        val host=standIn()
        val before=host.session.engine.call("hash").str("hash")
        relay.refuse=why
        host.resign()
        until("refused") {resigned().size==1 && host.pitch!!.canWrite}
        until("told") {host.toast=="That did not work. Try again in a moment."}
        until("back to the pitch's board") {host.pitch!!.canWrite}
        assertEquals(before,host.session.engine.call("hash").str("hash"))
        assertEquals(Page.BOARD,host.page)
        assertEquals("",host.pitch!!.status)
        host.toast=""
        host.resign()
        until("again") {resigned().size==2 && host.pitch!!.canWrite}
        assertEquals("",host.toast)
        assertNotEquals(before,host.session.engine.call("hash").str("hash"))
    }
    /** Confirmed while a throw is still being shown: it goes in once the board is still. */
    @Test fun resigningDuringAThrowWaitsForIt()=match {
        until("ready") {games.count {it.session.ready}==1}
        val thrower=games.first {it.session.ready}
        val other=games.first {it!==thrower}
        throwNow(thrower)
        until("the throw arrives",listOf(thrower)) {other.session.busy}
        other.resign()
        other.resign()
        assertEquals(emptyList(),resigned())
        until("sent") {resigned().isNotEmpty() && games.none {it.session.busy}}
        delay(200)
        assertEquals(listOf(other.pitch!!.playingSide),resigned())
    }
    /** SKIP on a shared pitch cuts short what is played to this player, and the match goes on the same. */
    @Test fun skipEndsAThrowBeingShownOnASharedPitch()=match {
        until("ready") {games.count {it.session.ready}==1}
        val thrower=games.first {it.session.ready}
        val other=games.first {it!==thrower}
        throwNow(thrower)
        until("the throw arrives",listOf(thrower)) {other.session.busy}
        val skip=assertNotNull(Press(Control.TAP,Source.KEYBOARD,1.0).resolve(Context.PLAYBACK))
        assertEquals(Action.SKIP,skip.action)
        other.controls.play(other,skip)
        assertFalse(other.session.busy)
        until("both") {games.all {!it.session.busy && it.pitch!!.seq>0}}
        assertEquals(1,games.map {it.session.engine.call("hash").str("hash")}.toSet().size)
        assertEquals("",other.pitch!!.status)
    }
    /** What a pitch match's badges are worked out from is the whole match, also on a device that came
     *  back in the middle and was given the log again. */
    @Test fun aFinishedMatchIsPlayedAgainWhole()=match {
        until("ready") {games.count {it.session.ready}==1}
        throwNow(games.first {it.session.ready})
        until("thrown") {games.all {!it.session.busy && it.pitch!!.canWrite && it.pitch!!.seq>0}}
        relay.refuse="seq"
        two().resign()
        until("back") {two().pitch!!.canWrite && two().session.trail()?.getJSONArray("actions")?.length()==0}
        games.first().resign()
        until("over") {games.all {it.session.kind=="over" && !it.session.busy}}
        EngineCatalog().use {spare ->
            for(g in games) {
                val since=g.session.trail()!!.getJSONArray("actions")
                val facts=spare.engine().call("badges.facts",g.pitch!!.played(since).put("where","pitch").put("date","2026-12-24"))
                assertTrue(facts.optBoolean("ok"),facts.toString())
                assertEquals(g.session.winner,facts.child("match").str("winner"))
                val gained=assertNotNull(BadgeGains.of(spare.engine(),g.pitch!!.played(since),"pitch","2026-12-24",emptyMap(),g.pitch!!.playingSide,1))
                assertEquals(g.session.winner==g.pitch!!.playingSide,gained.gains.any {it.id=="winner" && it.level=="beginner"})
            }
        }
    }
    private fun Table.two()=games.last()
    /** The end card's first button plays the two of them again, on a window as small as the desktop's gets. */
    @Test fun aSharedMatchIsPlayedAgainFromTheEndCard()=match {
        until("ready") {games.count {it.session.ready}==1}
        val loser=games.first {it.session.ready}
        loser.resign()
        until("over") {games.all {it.page==Page.END}}
        val winner=games.first {it!==loser}
        winner.controls.source=Source.KEYBOARD
        ImageComposeScene(880,600,Density(1f),Dispatchers.Main) {DesktopUI(winner)}.use {scene ->
            repeat(20) {scene.render(System.nanoTime()).close();delay(20)}
            assertNotNull(winner.controls.select)()
            until("again") {games.all {it.pitch?.n==2 && it.page==Page.BOARD}}
        }
    }
    private fun Table.back(g:Game,race:Boolean=false) =
        g.join("abcdefgh",invite=if(race)ModePitch(g.accountId,KubbMode.SPEED) else null)
    /** The clock and the pieces go on while an answer is due; only this player's own actions wait. */
    @Test fun aRaceIsDrawnWhileAnAnswerIsDue()=match(race=true) {
        val racer=games.last()
        until("racing") {racer.session.ready}
        val s=racer.session
        val sent=relay.sent.size
        var drawn=0
        val was=s.changed
        s.changed={drawn++;was()}
        s.gate={false}
        repeat(12) {s.tick(.05);delay(50)}
        assertTrue(drawn>2,"the clock stood still ($drawn)")
        s.tap(System.nanoTime()/1e9)
        assertEquals(TimedThrow.Phase.THROW,s.stroke.phase)
        assertEquals(sent,relay.sent.size)
    }
    /** Another window in front stops no match, and takes no input; a minimized one draws nothing. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun aMatchGoesOnBehindAnotherWindow()=match(race=true) {
        val racer=games.last()
        until("racing") {racer.session.ready}
        var drawn=0
        val was=racer.session.changed
        racer.session.changed={drawn++;was()}
        val scene=androidx.compose.ui.ImageComposeScene(1280,800,androidx.compose.ui.unit.Density(1f)) {DesktopUI(racer)}
        try {
            suspend fun frames():Int {
                scene.render(System.nanoTime());drawn=0
                repeat(20) {scene.render(System.nanoTime());delay(40)}
                return drawn
            }
            racer.active=false
            assertTrue(frames()>2,"behind another window")
            racer.hidden=true
            frames()
            assertEquals(0,frames(),"minimized")
        } finally {scene.close()}
    }
    /** A race is made again whole after a blip in the line: the menu stays open over it. */
    @Test fun aBlipLeavesTheMenuOpen()=match(race=true) {
        val racer=games.last()
        until("racing") {racer.session.ready}
        racer.push(Page.MENU)
        // the first try may come at once: the relay counts it, a look at `connected` could miss it
        val joins=relay.joins
        relay.cut(racer.pitch!!.you)
        until("back") {relay.joins>joins && racer.pitch!!.canWrite && racer.pitch!!.shown}
        assertEquals(Page.MENU,racer.page)
    }
    /** A new player whose first game came by a friend's link: Home has the way back to it, and the
     *  account, asked again when the pitch is left, opens the other modes. */
    @Test fun aFriendsMatchOpensTheModesOnceLeft()=match(race=true) {
        val g=games.last()
        assertEquals(listOf(Offer.LOCKED,Offer.LOCKED,Offer.RESUME),g.offers().map {it.second})
        listed="""[{"tag":"PLAY2345","over":false}]"""
        g.home()
        until("open") {g.offers().all {it.second==Offer.OPEN}}
        assertEquals(4,g.offers().size)
    }
    /** A race against the computer waits after the window was minimized, until GO ON. */
    @Test fun aSoloRaceWaitsForThePlayer()=match {
        val g=games.first()
        g.home()
        g.startMode(KubbMode.SPEED)
        until("racing") {g.session.racing && g.session.ready}
        g.session.holdRace()
        assertTrue(g.held)
        assertFalse(g.session.ready)
        assertEquals(Context.MENU,g.context(Source.KEYBOARD,1.0))
        val at=g.session.raceTime
        g.session.tick(1.0)
        assertEquals(at,g.session.raceTime)
        g.session.goOn()
        assertFalse(g.held)
        g.session.tick(1.0)
        assertTrue(g.session.raceTime>at)
    }
    /** A match that ends behind a player's open menu shows its end card once the menu is closed. */
    @Test fun aMatchThatEndedBehindTheMenuShowsItsEnd()=match {
        until("ready") {games.any {it.session.ready}}
        val (gone,reader)=games
        reader.push(Page.MENU);reader.push(Page.SETTINGS)
        gone.resign()
        until("over") {gone.page==Page.END && reader.session.kind=="over" && !reader.session.busy}
        assertEquals(Page.SETTINGS,reader.page)
        reader.back()
        assertEquals(Page.MENU,reader.page)
        reader.back()
        assertEquals(Page.END,reader.page)
    }
    /** Closing the window in a match asks once. */
    @Test fun closingInAMatchAsks()=match {
        val g=games.first()
        until("ready") {games.any {it.session.ready}}
        var closed=false
        assertFalse(g.mayClose {closed=true})
        assertEquals("Close the game?",g.confirmed!!.title)
        g.back()
        assertNull(g.confirmed)
        assertFalse(g.mayClose {closed=true})
        g.back()
        g.push(Page.MENU);g.push(Page.SETTINGS)
        assertTrue(!g.mayClose {closed=true},"with a page open over the match")
        g.confirmed!!.yes()
        assertTrue(closed)
        assertTrue(g.mayClose {},"asked already")
        g.confirmed=null
        g.back();g.back()
        g.resign()
        until("over") {g.page==Page.END}
        assertTrue(g.mayClose {})
    }
    /** A Kubb pitch with a PIN asks for it in words, and takes it in the same place. */
    @Test fun aPitchWithAPinAsksForIt()=match {
        val g=games.last()
        g.home()
        relay.drop(relay.members.objects().last().str("id"))
        relay.pin="1234"
        back(g)
        until("refused") {g.pitch!!.stopped}
        assertEquals(ModePitch.PIN,g.pitch!!.status)
        assertEquals(Page.LOBBY,g.page)
        val r=g.pitch!!
        assertEquals("needed",r.asksPin!!.str("why"))
        assertEquals("Sunny Holly",r.asksHost)
        relay.pinWait=60_000
        r.joinWithPin("9999")
        until("told to wait") {r.stopped && r.asksPin?.str("why")=="wait"}
        assertTrue(r.pinWaits)
        relay.pinWait=0
        r.joinWithPin("4321")
        until("told it is wrong") {r.stopped && r.asksPin?.str("why")=="wrong"}
        assertFalse(r.pinWaits)
        r.joinWithPin("1234")
        until("in") {r.connected}
        assertNull(r.asksPin)
    }
    /** The desktop's window takes Enter before the page does: in the PIN's boxes, which keep the focus, it is JOIN. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun enterInThePinBoxesJoins()=match {
        val g=games.last()
        g.controls.source=Source.KEYBOARD
        g.home()
        relay.drop(relay.members.objects().last().str("id"))
        relay.pin="1234"
        back(g)
        until("refused") {g.pitch!!.stopped && g.pitch!!.asksPin!=null}
        val r=g.pitch!!
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            fun drawn(check:()->Boolean):Boolean {scene.render(System.nanoTime()).close();return check()}
            until("the boxes have the focus") {drawn {g.controls.submit!=null}}
            // a page's first button takes the focus a frame later, unless a field is typed in
            repeat(10) {drawn {true};delay(10)}
            assertNotNull(g.controls.submit,"and they keep it")
            val pane=java.awt.Canvas()
            fun key(code:Int,char:Char)=java.awt.event.KeyEvent(pane,java.awt.event.KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,code,char)
            for(c in "1234") {
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key(c.code),
                    androidx.compose.ui.input.key.KeyEventType.KeyDown,c.code,nativeEvent=key(c.code,c)))
                drawn {true}
            }
            assertTrue(r.stopped,"four numbers alone do not join")
            assertTrue(g.keys(key(java.awt.event.KeyEvent.VK_ENTER,'\n'),Keyboard()))
            until("in") {drawn {r.connected && g.controls.submit==null}}
        }
    }
    /** The throw for first is waited for a week too, and the card says so as on any later turn (the web's `longDue`). */
    @Test fun aWeekWithoutTheThrowForFirstIsOffered()=match(ballpark=true) {
        val (one,two)=games
        until("the throw for first") {games.all {it.session.ready && it.session.kind=="togo"}}
        throwNow(one)
        until("thrown") {one.pitch!!.seq>0 && games.none {it.session.busy} && one.pitch!!.canWrite}
        assertEquals("togo",one.session.kind)
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) {DesktopUI(one)}.use {scene ->
            suspend fun press() {
                repeat(12) {scene.render(System.nanoTime()).close();delay(15)}
                for(type in listOf(PointerEventType.Press,PointerEventType.Release))
                    scene.sendPointerEvent(type,Offset(450f,232f),button=PointerButton.Primary)
                scene.render(System.nanoTime()).close()
            }
            press()
            assertEquals(emptyList(),resigned(),"nothing is offered before the pitch says so")
            relay.claim=1000
            relay.cut(one.pitch!!.you)
            until("back") {relay.joins==3 && one.pitch!!.canWrite}
            press()
            until("over") {games.all {it.session.kind=="over"}}
            assertEquals(listOf(two.pitch!!.playingSide),resigned())
            assertTrue(relay.sent.last().optBoolean("claim"))
            assertEquals(one.pitch!!.playingSide,one.session.winner)
        }
    }
    /** Home is not leaving: the seat, and the match, are there on the way back (the web's HOME). */
    @Test fun goingHomeKeepsTheSeat()=match {
        for(g in games) {
            val side=g.pitch!!.playingSide
            val you=g.pitch!!.you
            g.home()
            until("away") {relay.members.objects().any {it.str("id")==you && !it.optBoolean("connected")}}
            back(g)
            until("back") {g.page==Page.BOARD && g.pitch!!.playingSide==side}
        }
        assertEquals(emptyList(),relay.left.toList())
    }
    /** Play again is for the same two: it waits for one who has gone, and says for whom. */
    @Test fun playAgainWaitsForWhoeverHasGone()=match { playedAgainOnceBack() }
    @Test fun aRaceIsRunAgainOnceBothAreBack()=match(race=true) { playedAgainOnceBack(true) }
    private suspend fun Table.playedAgainOnceBack(race:Boolean=false) {
        val (host,friend)=games
        until("ready") {games.any {it.session.ready}}
        host.resign()
        until("over") {games.all {it.page==Page.END && it.pitch!!.canWrite}}
        val name=friend.name
        friend.home()
        until("away") {host.pitch!!.members.objects().any {!it.optBoolean("connected")}}
        host.pitch!!.edit("backToLobby",obj("n" to host.pitch!!.n,"win" to host.session.winner,"again" to true))
        until("waiting") {host.page==Page.LOBBY && host.pitch!!.waitingFor!=null}
        if(!race)assertEquals(name,host.pitch!!.waitingFor)
        delay(300)
        assertEquals(0,host.pitch!!.n,"nothing starts without them")
        back(friend,race)
        until("again") {games.all {it.pitch?.n==2 && it.page==Page.BOARD}}
        assertNull(host.pitch!!.waitingFor)
    }
    /** Somebody who left for good takes their name off the team: the computer never gets the seat. */
    @Test fun aSeatLeftForGoodIsFreeAgain()=match(race=true) {
        val (host,friend)=games
        until("ready") {games.any {it.session.ready}}
        host.resign()
        until("over") {games.all {it.page==Page.END && it.pitch!!.canWrite}}
        val gone=friend.pitch!!.you
        friend.home()
        relay.drop(gone)
        host.pitch!!.edit("backToLobby",obj("n" to host.pitch!!.n,"win" to host.session.winner,"again" to true))
        // backing out of the match can come first, so the pitch hears of the leaver again
        until("lobby") {host.page==Page.LOBBY && host.pitch!!.canWrite}
        until("free") {listOf("A","B").count {ModePitch.seats(host.pitch!!.doc,it).isBlank()}==1}
        delay(300)
        assertEquals(0,host.pitch!!.n)
    }
    /** Both throw from A's end of a pitch of their own, so both see it alike. */
    @Test fun bothRacersLookDownTheirOwnPitch()=match(race=true) {
        until("racing") {games.all {it.session.ready}}
        assertEquals(setOf("A","B"),games.map {it.pitch!!.playingSide}.toSet())
        // the kubb to throw at is at the far end, eight metres away, for both
        until("aim") {games.all {it.session.state.child("aim").child("marker").has("y")}}
        for(g in games) {
            assertEquals("A",g.session.state.str("view"))
            assertEquals(8.0,g.session.state.child("aim").child("marker").num("y"),.01)
        }
    }
    /** Each racer gives up their own lane, a refused one is told, and the race goes on until then. */
    @Test fun aRacerGivesUpTheirOwnLane()=match(race=true) {
        val racer=games.last()
        until("racing") {racer.session.ready}
        relay.refuse="seq"
        racer.resign()
        until("told") {racer.toast=="That did not work. Try again in a moment." && racer.pitch!!.canWrite}
        assertEquals(Page.BOARD,racer.page)
        racer.toast=""
        racer.resign()
        until("sent") {resigned().size==2}
        assertEquals(listOf(racer.pitch!!.playingSide,racer.pitch!!.playingSide),resigned())
        assertEquals(racer.pitch!!.playingSide,relay.sent.last {it.child("a").str("type")=="resign"}.str("lane"))
        until("over") {games.all {it.page==Page.END}}
    }
}
