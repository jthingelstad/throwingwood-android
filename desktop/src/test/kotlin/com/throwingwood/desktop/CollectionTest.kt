package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.CopyOnWriteArrayList
import com.throwingwood.renderer.Session
import com.throwingwood.renderer.Backyard
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.file.Files
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.*

class CollectionTest {
    private companion object { val GAME="a1".repeat(16) }
    private class Site:okhttp3.mockwebserver.Dispatcher() {
        @Volatile var count=72
        @Volatile var soundCount=72
        @Volatile var offline=false
        lateinit var dir:java.io.File
        @Volatile var broken=false
        @Volatile var ended=false
        @Volatile var spent=false
        @Volatile var elsewhere=false
        @Volatile var refuseHere=false
        @Volatile var card:Any=JSONObject.NULL
        @Volatile var oldApi=false
        @Volatile var badges=JSONArray()
        @Volatile var owner="first"
        @Volatile var bought=false
        /** As the last save left them: none saved is the first eight. */
        @Volatile var saved=emptyList<String>()
        val favorite get()=saved==listOf("wave-73")
        @Volatile var leakedCookie=false
        @Volatile var result:JSONObject?=null
        val results=CopyOnWriteArrayList<JSONObject>()
        val frames=CopyOnWriteArrayList<JSONObject>()
        private fun inventory(mine:Boolean):JSONObject {
            val owns=mine && bought
            return obj("owned" to JSONArray((1..8).map { "wave-$it" }+if(owns)listOf("wave-73") else emptyList()),
                "fav" to JSONArray(if(mine)saved else emptyList()),
                "prices" to obj("club" to 8),"balance" to if(owns)12 else 20)
        }
        @Synchronized override fun dispatch(request:RecordedRequest):MockResponse {
            if(offline)return MockResponse().setResponseCode(503)
            val path=request.path.orEmpty()
            val cookie=request.getHeader("Cookie")
            val mine=cookie=="tw_session=first"
            if(!path.startsWith("/api/") && cookie!=null)leakedCookie=true
            val res=MockResponse()
            val data=when(path) {
                "/api/account/card-token" -> obj("card" to if(bought)"new" else "old")
                "/ws?pitch=abcdefgh" -> return res.withWebSocketUpgrade(object:WebSocketListener() {
                    override fun onMessage(webSocket:WebSocket,text:String) {
                        val frame=JSONObject(text)
                        frames+=frame
                        if(frame.str("t")=="join")webSocket.send(obj("t" to "joined","v" to 0,"s" to 1,
                            "members" to JSONArray(),"host" to "bob").toString())
                    }
                    override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null) }
                })
                "/versions.json" -> obj("schema" to 1,"social" to obj("badges" to true,"emotes" to true))
                "/badges.json" -> obj("v" to 1,"badges" to JSONArray(if(count==73)listOf("winner","newBadge") else listOf("winner")).let { ids->
                    JSONArray(ids.strings().map { obj("id" to it,"name" to it,"levels" to obj("one" to 1),
                        "icon" to "/art/badges/$it-{level}-{size}.png") })
                })
                "/art/badges/newBadge-one-256.png" -> return res.setBody("new icon")
                "/art/emotes/catalog.json" -> if(broken)obj("schemaVersion" to 1) else obj("schemaVersion" to 1,
                    "catalogRevision" to "rev-$count","emotes" to JSONArray((1..count).map {
                        obj("id" to "wave-$it","n" to it,"tier" to "club","defaultAvailable" to (it<=8),
                            "name" to "Wave $it","asset" to "$it.png","still" to "still-$it.png",
                            "byteLength" to 100,"sha256" to "a".repeat(64),"revision" to "a")
                    }))
                "/art/emotes/sound-index.json" -> obj("schemaVersion" to 1,"catalogRevision" to "rev-$soundCount",
                    "format" to "wav","emotes" to JSONObject().apply { for(i in 1..soundCount)put("wave-$i",
                        obj("animationRevision" to "a","asset" to "$i.wav","byteLength" to 40,"sha256" to "b".repeat(64))) })
                "/api/account/verify" -> {
                    res.addHeader("Set-Cookie","tw_session=$owner; Path=/; HttpOnly")
                    obj("account" to obj("id" to owner,"card" to card))
                }
                "/api/account" -> if(ended)return res.setResponseCode(401).setBody(obj("error" to "signed-out").toString())
                    else obj("account" to obj("id" to owner))
                "/api/account/signout" -> obj()
                "/api/account/chips?variant=any" -> if(oldApi)return res.setResponseCode(400).setBody(obj("error" to "bad-variant").toString())
                    else obj("balance" to inventory(mine).optInt("balance"),"modes" to JSONArray(),"payments" to JSONArray())
                "/api/account/chips" -> obj("balance" to inventory(mine).optInt("balance"))
                "/api/account/badges" -> obj("badges" to badges)
                "/api/account/emotes" -> inventory(mine)
                "/api/account/use-here" -> {
                    if(refuseHere)return res.setResponseCode(503)
                    elsewhere=false;obj()
                }
                "/api/account/emotes/buy" -> {
                    if(elsewhere)return res.setResponseCode(409).setBody(obj("error" to "active-elsewhere").toString())
                    if(spent)return res.setResponseCode(409).setBody(obj("error" to "chips").toString())
                    if(mine && JSONObject(request.body.readUtf8()).str("id")=="wave-73")bought=true
                    inventory(mine)
                }
                "/api/account/emotes/fav" -> {
                    if(mine)saved=JSONObject(request.body.readUtf8()).strings("fav")
                    inventory(mine)
                }
                "/api/game" -> {
                    result=JSONObject(request.body.readUtf8())
                    results+=checkNotNull(result)
                    obj("id" to GAME,"reward" to obj("amount" to 4))
                }
                else -> return res.setResponseCode(404)
            }
            return res.setBody(data.toString())
        }
    }
    private fun local(taught:Boolean=false,credentials:Credentials?=null,test:suspend (Site,Game)->Unit) {
        val dir=Files.createTempDirectory("locker").toFile()
        val folder=dir
        if(taught)Checkpoints(dir,"hand-taught").save(obj("handTaught" to true))
        val site=Site().apply { this.dir=folder }
        val server=MockWebServer().apply { dispatcher=site;start(InetAddress.getByName("127.0.0.1"),0) }
        try {
            val http="http://127.0.0.1:${server.port}"
            val endpoints=Endpoints(http,http.replace("http","ws"),http,true)
            runBlocking {
                withContext(Dispatchers.Main) { Game(dir,endpoints,credentials==null,localCredentials=credentials).use { test(site,it) } }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }
    private suspend fun until(check:()->Boolean)=withTimeout(8_000) { while(!check())delay(10) }

    /** Upright, the kubb aimed at is in the middle of the screen: the bot's emote stays left of it. */
    @Test fun theBotsEmoteIsClearOfTheKubbAimedAt()=local(taught=true) {_,g->
        for((w,h) in listOf(360 to 640,390 to 844,768 to 1024))for(cue in listOf(false,true)) {
            val at=emotePlace(true,w.dp,h.dp,66.dp,cue)
            assertEquals(0.dp,at.x)
            assertTrue(at.x+EMOTE_WIDTH<(w/2).dp,"$w x $h")
            assertTrue(at.y>=66.dp,"under the header")
        }
        for((w,h) in listOf(1280 to 800,844 to 390)) {
            val at=emotePlace(true,w.dp,h.dp,66.dp,false)
            assertEquals((w/2).dp,at.x+EMOTE_WIDTH/2)
            val mine=emotePlace(false,w.dp,h.dp,66.dp,false)
            assertTrue(mine.y+EMOTE_HEIGHT<h.dp && mine.y>at.y)
        }
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until {g.showEmotes && g.known.isNotEmpty()}
        g.startMode(KubbMode.entries.first())
        for((name,size) in mapOf("upright" to (390 to 844),"wide" to (1280 to 800),"sideways" to (844 to 390)))
            ImageComposeScene(size.first,size.second,Density(1f)) {DesktopUI(g)}.let {scene->
                var time=System.nanoTime()
                repeat(8) {time+=100_000_000;scene.render(time).close()}
                g.bubble=Bubble("wave-1","opponent","","Beginner")
                repeat(4) {time+=100_000_000;scene.render(time).close();delay(100)}
                scene.render(time).use {java.io.File("build/review/emotes","far-$name.png").apply {parentFile.mkdirs();writeBytes(it.encodeToData()!!.bytes)}}
                g.bubble=null
                scene.close()
            }
    }

    @Test fun soloModesUseTheSamePrivatePicker()=local(taught=true) {site,g->
        site.count=73
        site.bought=true
        site.saved=listOf("wave-73")
        val player=assertNotNull(g.login).verify("player@example.test","123456")
        g.setAccount(player)
        until {g.showEmotes && "wave-73" in g.favorites && g.known.size==73}
        for(mode in KubbMode.entries.drop(1)) {
            g.startMode(mode)
            assertEquals(mode.id,g.session.variant.str("id"))
            assertTrue(g.showEmotes)
            g.push(Page.PICK)
            val pages=PitchSocial.pickerPages(g.known.map {it.str("id")},g.favorites,g.owned)
            assertEquals(listOf("wave-73"),pages.first())
            assertTrue("wave-1" in pages.last())
            // over the pitch, which goes on under it; a press beside it closes it and throws nothing
            assertEquals(Page.BOARD,g.onScreen)
            ImageComposeScene(1280,800,Density(1f)) {DesktopUI(g)}.let {scene->
                var time=System.nanoTime()
                fun render()=repeat(3) {time+=100_000_000;scene.render(time).close()}
                render()
                scene.render(time).use {java.io.File("build/review/emotes","${mode.id}.png").apply {parentFile.mkdirs();writeBytes(it.encodeToData()!!.bytes)}}
                val throwing=g.session.stroke.phase
                for(type in listOf(PointerEventType.Press,PointerEventType.Release))
                    scene.sendPointerEvent(type,androidx.compose.ui.geometry.Offset(1160f,730f),type=PointerType.Mouse,button=PointerButton.Primary)
                render()
                assertEquals(Page.BOARD,g.page)
                assertEquals(throwing,g.session.stroke.phase)
                scene.close()
            }
            g.sendEmote("wave-73")
            assertEquals("wave-73",g.bubble?.id)
            g.sendEmote("wave-1")
            assertEquals("wave-1",g.bubble?.id)
            g.sendEmote("wave-9")
            assertEquals("wave-1",g.bubble?.id)
            assertNull(g.pitch)
            g.home()
        }
        assertTrue(site.frames.isEmpty())
    }

    @Test fun sameCacheNewCatalogSoundSkewAndOfflineBadge()=local { site,g->
        var clock=0L
        val store=CatalogStore(g.api,g.art){clock}
        assertEquals(72,store.refresh().entries.size)
        site.count=73
        assertEquals(72,store.refresh().entries.size)
        val next=store.refresh("wave-73")
        assertTrue(next.has("wave-73"))
        assertNotEquals(next.catalog.str("catalogRevision"),next.sounds.str("catalogRevision"))
        val path=assertNotNull(Catalogs.icon(next.badges,"newBadge","one"))
        assertEquals("art/badges/newBadge-one-256.png",path)
        assertEquals("new icon",g.api.file(g.art,path).readText())
        site.soundCount=73
        clock+=30_001
        assertEquals("rev-73",store.refresh().sounds.str("catalogRevision"))
        site.broken=true
        clock+=300_001
        assertTrue(store.refresh().has("wave-73"))
        site.offline=true
        val warm=CatalogStore(g.api,g.art).refresh()
        assertTrue(warm.has("wave-73"))
        assertEquals(path,Catalogs.icon(warm.badges,"newBadge","one"))
        assertEquals("new icon",g.api.file(g.art,path).readText())
    }

    @Test fun buyingRenewsTheCardForPlayersAndSpectators() {
        for(watch in listOf(false,true))local { site,g->
            site.count=73;site.soundCount=73
            g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
            until { g.known.size==73 && g.emotes.has("owned") }
            g.join("abcdefgh",watch=watch)
            until { g.pitch?.connected==true }
            assertEquals("old",site.frames.first().str("card"))
            g.buy("wave-73")
            until { g.pitch?.connected==true && site.frames.size>=2 }
            assertEquals("new",site.frames.last().str("card"))
            g.sendEmote("wave-73")
            until { site.frames.last().str("t")=="emote" }
            assertEquals("wave-73",site.frames.last().str("id"))
            assertEquals(if(watch)"spectator" else "you",g.bubble?.role)
        }
    }

    @Test fun onlyTheStartingAccountGetsTheSoloResult()=local { site,g->
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("player@example.test","123456"))
        until { g.emotes.has("owned") }
        g.page=Page.BOARD
        g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",12))
        assertEquals("first",g.session.track.str("owner"))
        g.session.act(obj("type" to "resign","side" to "A"))
        until { g.prize.optInt("amount")==4 }
        assertEquals("first",site.result?.str("forAccount"))
        assertEquals("desktop",site.result?.child("g")?.str("client"))
        assertEquals(Page.END,g.page)
    }

    @Test fun aGuestsModeGameGoesToTheAccountThatSignsIn()=local(taught=true) { site,g->
        g.startMode(KubbMode.POWER)
        g.session.act(obj("type" to "resign","side" to g.session.need.str("side")))
        until { g.session.tick(5.0);g.page==Page.END }
        val uuid=g.session.track.str("uuid")
        assertTrue(g.queued(uuid),"the end card says it can be kept")
        assertTrue(site.results.isEmpty())
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("player@example.test","123456"))
        until { site.results.isNotEmpty() && !g.queued(uuid) }
        assertEquals("first",site.results.single().str("forAccount"))
        assertEquals(Page.END,g.page)
        // theirs on this device too, so the card can follow what it pays, and no longer the guest's
        fun history(owner:String):List<JSONObject> {
            val key=java.security.MessageDigest.getInstance("SHA-256").digest(owner.encodeToByteArray()).joinToString("") { "%02x".format(it) }
            return Checkpoints(site.dir,"history-POWER-$key").read().items("games")
        }
        assertEquals("first",g.session.track.str("owner"))
        assertEquals(GAME,history("first").single().str("modeGameId"))
        assertTrue(history("").isEmpty())
        // once, whoever signs in next
        login.signOut();g.setAccount(null)
        site.owner="second"
        g.setAccount(login.verify("second@example.test","123456"))
        delay(300)
        assertEquals(1,site.results.size)
    }

    /** 3.2 kept a session and no owner: its first launch as 4.0, with no signal. */
    private class Upgraded:Credentials {
        val kept=java.util.concurrent.ConcurrentHashMap<String,String>(mapOf("account" to "tw_session=first"))
        override fun read(key:String)=kept[key]
        override fun put(key:String,value:String?) { if(value==null)kept.remove(key) else kept[key]=value }
    }
    /** One Power match finished and one Kubb match begun. Their uuids. */
    private suspend fun Game.playUnheard():Pair<String,String> {
        startMode(KubbMode.POWER)
        session.act(obj("type" to "resign","side" to session.need.str("side")))
        until { session.tick(5.0);page==Page.END }
        val done=session.track.str("uuid")
        home()
        play(false)
        until { saveExists }
        return done to session.track.str("uuid").also { home() }
    }
    @Test fun gamesBeforeTheAccountIsHeardFromAreItsOwn()=local(taught=true,credentials=Upgraded()) {site,g->
        site.offline=true
        assertFailsWith<Refusal> { g.api.send("account") }
        val (done,begun)=g.playUnheard()
        assertTrue(g.saveExists,"offered before the account is heard from")
        assertTrue(g.queued(done))
        site.offline=false
        g.setAccount(g.api.send("account").child("account"))
        until { site.results.isNotEmpty() && !g.queued(done) }
        assertEquals("first",site.results.single().str("forAccount"))
        assertTrue(g.saveExists,"and after")
        g.play()
        assertEquals(begun,g.session.track.str("uuid"))
        assertEquals("first",g.session.track.str("owner"))
        g.home()
        // a guest here later has none of it
        assertEquals("",g.api.unheard)
        g.setAccount(null)
        g.api.send("account/signout","POST",obj())
        assertFalse(g.saveExists)
    }
    /** The write fails the first time (a folder in its place): the match is claimed the next. */
    @Test fun aClaimThatCannotBeWrittenIsTriedAgain()=local(taught=true,credentials=Upgraded()) {site,g->
        site.offline=true
        val begun=g.playUnheard().second
        site.offline=false
        val key=java.security.MessageDigest.getInstance("SHA-256").digest("first".encodeToByteArray()).joinToString("") { "%02x".format(it) }
        val block=java.io.File(site.dir,"backyard-4-$key").apply { mkdirs();resolve("in the way").writeText("") }
        val account=g.api.send("account").child("account")
        g.setAccount(account)
        assertTrue(g.api.unheard.isNotEmpty())
        block.deleteRecursively()
        g.setAccount(account)
        assertEquals("",g.api.unheard)
        assertTrue(g.saveExists)
        g.play()
        assertEquals(begun,g.session.track.str("uuid"))
    }
    @Test fun gamesOfASessionThatEndedUnheardGoToNobodyElse()=local(taught=true,credentials=Upgraded()) {site,g->
        site.offline=true
        val (done,_)=g.playUnheard()
        site.offline=false
        site.ended=true
        assertFailsWith<Refusal> { g.api.send("account") }
        assertFalse(g.saveExists,"not a guest's")
        site.ended=false
        site.owner="second"
        g.setAccount(g.api.send("account/verify","POST",obj()).child("account"))
        delay(300)
        assertFalse(g.saveExists)
        assertTrue(site.results.isEmpty(),"another account's game")
        assertTrue(g.queued(done))
    }

    /** A match the computer gives up on its first turn: a win. */
    private suspend fun Game.win() {
        backyard=backyard.copy(togo=false)
        play(false)
        until { page==Page.BOARD }
        var n=0
        while(session.need.str("side")!="B" && n++<200) {
            session.tick(5.0)
            if(!session.ready || session.need.str("side")!="A")continue
            val t=100.0*n
            val dial=session.state.child("dial").getJSONObject("timing")
            val power=t+dial.num("back")/dial.num("descent")
            session.tap(t);session.tap(power);session.tap(power+(dial.num("back")+dial.num("stop"))/dial.num("sweep"))
        }
        assertEquals("B",session.need.str("side"))
        session.act(obj("type" to "resign","side" to "B"))
        until { session.tick(5.0);page==Page.END }
        assertEquals("A",session.winner)
    }

    @Test fun aMatchShowsTheLevelsItEarnedWithoutWaitingForTheServer()=local(taught=true) { site,g->
        // 9 won: this one is the 10th, and the api's list goes on saying 9 until it has checked it
        site.badges=JSONArray(listOf(obj("id" to "winner","count" to 9,"level" to "beginner")))
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until { g.badges.has("badges") && g.enabled("badges") }
        g.win()
        until { g.newBadges.isNotEmpty() }
        val gain=g.newBadges.first { it.id=="winner" }
        assertEquals("winner" to "club",gain.id to gain.level)
        assertTrue(Phrases.has(gain.name))
        // the next match neither shows it again nor starts with it on the card
        g.home()
        assertTrue(g.newBadges.isEmpty())
        g.win()
        delay(1500)
        assertTrue(g.newBadges.none { it.id=="winner" })
    }

    @Test fun nothingIsCalledNewBeforeTheBadgesAreRead()=local(taught=true) { site,g->
        g.win()
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until { g.badges.has("badges") }
        delay(500)
        assertTrue(g.newBadges.isEmpty())
    }

    @Test fun anApiThatDoesNotKnowTheModesStillSaysTheBalance() {
        for(old in listOf(false,true))local { site,g->
            site.oldApi=old
            g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
            until { chipsKnown(g.chips) }
            assertEquals(20,g.chips.optInt("balance"))
            assertEquals(!old,g.chips.has("payments"))
        }
    }

    @Test fun aBuyWithChipsSpentElsewhereSaysSo()=local { site,g->
        site.count=73;site.spent=true
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until { g.known.size==73 && g.emotes.has("owned") }
        g.buy("wave-73")
        assertEquals("Need more chips",g.toast)
        assertTrue(Phrases.has(g.toast))
        assertFalse("wave-73" in g.owned)
    }

    /** The Shop's way on when another device is in use: USE HERE takes it over and buys nothing. */
    @Test fun theShopCanTakeOverFromAnotherDevice()=local { site,g->
        site.count=73;site.elsewhere=true;site.refuseHere=true
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until { g.known.size==73 && g.emotes.has("owned") }
        g.buy("wave-73")
        assertEquals(ACTIVE_SHOP,g.toast)
        assertTrue(g.shopElsewhere)
        g.useHere()
        assertEquals(ACTIVE_FAILED,g.toast)
        assertTrue(g.shopElsewhere,"it did not work: the button stays")
        site.refuseHere=false
        g.useHere()
        assertEquals("",g.toast)
        assertFalse(g.shopElsewhere)
        assertFalse(site.bought)
        g.buy("wave-73")
        assertTrue("wave-73" in g.owned)
    }

    @Test fun onlySomebodyWhoHasPlayedIsWelcomedBack()=local(taught=true) { site,g->
        site.card=obj("name" to "Kind Kapok","king" to "day-king")
        g.setAccount(assertNotNull(g.login).verify("player@example.test","123456"))
        until { g.emotes.has("owned") }
        assertTrue(g.card.has("name"))
        assertFalse(g.returning,"a new account has nothing to come back to")
        g.startMode(KubbMode.POWER)
        g.session.act(obj("type" to "resign","side" to g.session.need.str("side")))
        until { g.session.tick(5.0);g.page==Page.END }
        assertTrue(g.returning)
    }

    @Test fun purchasesFollowTheAccountAndLocalReactionsStayLocal()=local { site,g->
        site.count=73;site.soundCount=73
        val login=assertNotNull(g.login)
        suspend fun signIn(owner:String) {
            site.owner=owner
            g.setAccount(login.verify("player@example.test","123456"))
            until { g.emotes.has("owned") && g.known.size==73 && g.chips.has("balance") }
        }
        signIn("first")
        assertEquals(8,g.price(g.known.last()))
        g.buy("wave-73")
        g.buy("wave-73")
        // a tap puts an emote in the favorites or takes it out: eight at most, one at least
        g.star("wave-73")
        assertEquals(8,g.favorites.size)
        assertEquals("You have eight favorites. Take one off first.",g.toast)
        g.star("wave-1");g.star("wave-73")
        assertEquals("wave-73",g.favorites.last(),"shown before it is saved")
        for(i in 2..8)g.star("wave-$i")
        g.star("wave-73")
        assertEquals("Keep at least one favorite.",g.toast)
        until { site.favorite }
        assertEquals(12,g.chips.optInt("balance"))
        assertEquals(listOf("wave-73"),g.favorites)
        g.practice()
        g.sendEmote("wave-73")
        assertNull(g.pitch)
        assertEquals("wave-73",g.bubble?.id)
        g.play(false)
        g.sendEmote("wave-73")
        assertEquals("you",g.bubble?.role)
        assertNull(g.pitch)
        g.home()
        g.push(Page.PICK)
        val turns=mutableListOf<Boolean>()
        g.pickTurn={ turns+=it;true }
        g.press(Press(Control.RB,Source.XBOX,1.0))
        g.press(Press(Control.PAGE_UP,Source.KEYBOARD,2.0))
        assertEquals(listOf(true,false),turns)
        g.back()
        login.signOut();g.setAccount(null)
        assertTrue(g.owned.isEmpty())
        signIn("second")
        assertFalse("wave-73" in g.owned)
        assertFalse("wave-73" in g.favorites)
        login.signOut();g.setAccount(null)
        signIn("first")
        assertEquals(listOf("wave-73"),g.favorites)
        assertTrue("wave-73" in g.owned)
        assertFalse(site.leakedCookie)
    }
}
