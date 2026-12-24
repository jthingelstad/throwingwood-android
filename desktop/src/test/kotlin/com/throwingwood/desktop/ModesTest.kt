package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

/** Sample the exposed ground on either side of the card. A correct mode
 * title alone used to pass even with the Park behind every lobby and result.
 * Check the two field paints from PitchCanvas without pinning camera or text. */
internal fun assertModeGround(file:File,mode:KubbMode) {
    val colors=when(mode) {
        KubbMode.BASEBALL -> setOf(0x66ad45,0x70b84e)
        KubbMode.POWER -> setOf(0x875749,0x815143)
        KubbMode.SPEED,KubbMode.MANY -> setOf(0x538559,0x64a16e)
        else -> error("Expected a mode field")
    }
    val image=javax.imageio.ImageIO.read(file)
    var field=0
    for(y in 0 until image.height step 12)for(x in 0 until image.width step 12) {
        if(x in image.width/4..3*image.width/4)continue
        if((image.getRGB(x,y) and 0xffffff) in colors)field++
    }
    assertTrue(field>20,"${file.name} did not show ${mode.scene} behind the card")
}

@OptIn(ExperimentalComposeUiApi::class)
class ModesTest {
    private fun config()=obj("engine" to "4.1","public" to JSONArray(listOf("baseball","speed","power")),
        "disabled" to JSONArray(),"beta" to JSONArray(listOf("power")))
    private fun <T> temp0(test:(File)->T):T {
        val root=Files.createTempDirectory("modes").toFile()
        return try { test(root) } finally {root.deleteRecursively()}
    }
    private fun temp(test:(File)->Unit) {
        val root=Files.createTempDirectory("modes").toFile()
        try { test(root) } finally {root.deleteRecursively()}
    }
    @Test fun invitationShowsItsFieldBeforeTheFirstLobbyUpdate()=temp {root->
        MockWebServer().use {server->
            server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
            val http="http://127.0.0.1:${server.port}"
            val site=Endpoints(http,http.replace("http","ws"),http,true)
            val credentials=object:Credentials {
                override fun read(key:String)=if(key=="account")"tw_session=local" else null
                override fun put(key:String,value:String?)=Unit
            }
            // Stay on the UI thread so no response can reach the lobby during the render.
            repeat(3) { server.enqueue(MockResponse().setBody("""{"card":"local-card"}""")) }
            SwingUtilities.invokeAndWait {
                Game(root,site,localCredentials=credentials).use {g->
                    g.setAccount(obj("id" to "host"))
                    for(mode in listOf(KubbMode.POWER,KubbMode.SPEED,KubbMode.BASEBALL)) {
                        g.join("abcdefgh",invite=ModePitch(g.accountId,mode))
                        assertEquals(Page.LOBBY,g.page)
                        assertFalse(assertNotNull(g.pitch).live)
                        picture(g,"${mode.name}-waiting",mode)
                    }
                }
            }
        }
    }
    @Test fun separateOwners()=temp {root->
        PublicModes(root).update(config())
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        Game(root).use {g->
            val hashes=mutableMapOf<String,String>()
            for(owner in listOf("","account-one","account-two")) {
                g.home()
                g.setAccount(if(owner=="")null else obj("id" to owner))
                assertFalse(g.saveExists)
                g.play(false)
                assertTrue(g.saveExists)
                assertEquals(owner,g.session.track.str("owner"))
                hashes[owner]=g.session.track.str("hash")
            }
            for((owner,hash) in hashes) {
                g.home()
                g.setAccount(if(owner=="")null else obj("id" to owner))
                g.play()
                assertEquals(owner,g.session.track.str("owner"))
                assertEquals(hash,g.session.track.str("hash"))
            }
        }
    }
    private fun paused(gates:PublicModes)=KubbMode.entries.filter(gates::disabled)
    /** Everybody has every mode: only a pause heard from the api takes one away, and it is kept. */
    @Test fun onlyAPauseHidesAMode()=temp {root->
        val gates=PublicModes(root)
        assertEquals(emptyList(),paused(gates))
        // another engine's answer, an old server's and nonsense hide nothing
        for(answer in listOf(config().put("engine","4.2"),obj(),config().put("disabled","power"),config().put("disabled",JSONArray().put(0)))) {
            assertFalse(gates.update(answer))
            assertEquals(emptyList(),paused(gates))
        }
        // nor does a server that has made none of them public
        assertTrue(gates.update(config().put("public",JSONArray())))
        assertEquals(emptyList(),paused(PublicModes(root)))
        assertTrue(gates.update(config().put("disabled",JSONArray(listOf("power")))))
        assertFalse(gates.update(obj()))
        for(read in listOf(gates,PublicModes(root)))assertEquals(listOf(KubbMode.POWER),paused(read))
        assertTrue(gates.update(config()))
        assertEquals(emptyList(),paused(PublicModes(root)))
    }
    /** Signed out, no network and the api never heard from: every mode still starts a game. */
    @Test fun aFirstRunOfflineOffersEveryMode() {
        val nowhere=Endpoints("http://127.0.0.1:9","ws://127.0.0.1:9","http://127.0.0.1:9",true)
        for(mode in KubbMode.entries.drop(1))temp {root->
            Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
            SwingUtilities.invokeAndWait {
                Game(root,nowhere).use {g->
                    g.refreshModes()
                    assertFalse(g.signed)
                    g.startMode(mode)
                    assertEquals("",g.error,mode.name)
                    assertEquals(Page.BOARD,g.page,mode.name)
                    assertEquals(mode.id,g.session.variant.str("id"))
                }
            }
        }
    }
    /** Whatever the account says, and signed out with no network. */
    @Test fun anAccountsOwnListDecidesNothing()=temp {root->
        val nowhere=Endpoints("http://127.0.0.1:9","ws://127.0.0.1:9","http://127.0.0.1:9",true)
        PublicModes(root).update(config().put("disabled",JSONArray(listOf("power"))))
        SwingUtilities.invokeAndWait {
            Game(root,nowhere).use {g->
                for(account in listOf(null,obj("id" to "a"),obj("id" to "a","modes" to JSONArray()),
                    obj("id" to "a","modes" to JSONArray(listOf("power")),"modesEnded" to JSONArray(listOf("speed","baseball"))))) {
                    g.setAccount(account)
                    assertEquals(listOf(KubbMode.POWER),KubbMode.entries.filterNot {g.modeAccess(it)},"$account")
                }
            }
        }
    }
    /** Kubb alone is open on Home until a finished match: throws or the lesson alone do not count. */
    @Test fun aFinishedGameOpensTheModes() {
        fun returning(play:(HandProgress)->Unit):Boolean {
            var seen=false
            temp {root->
                val progress=HandProgress(root){}
                progress.recognize(false)
                assertFalse(progress.returning)
                play(progress)
                seen=progress.returning
                assertEquals(seen,HandProgress(root){}.returning)
            }
            return seen
        }
        assertFalse(returning {it.decision(true)}) // a skipped lesson is no game
        assertFalse(returning {it.decision(false)})
        assertFalse(returning {p-> repeat(9) {p.released(it>2)}})
        assertTrue(returning {it.finish(true)})
        assertTrue(returning {it.finish(false)}) // a match on an older engine too
        assertTrue(returning {it.played()})
    }
    /** Whoever has the modes open today keeps them; before 4.0 it takes a throw, not a file. */
    @Test fun anExistingPlayerKeepsTheModes() {
        fun open(prepare:(File)->Unit)=temp0 {root-> prepare(root);Game(root).use {it.offers().map {o->o.second}.distinct()}}
        fun kept(vararg actions:JSONObject)=obj("log" to JSONArray(actions.map {obj("a" to it,"h" to "x")}))
        val mine=obj("type" to "throw");val bots=obj("type" to "throw","cpu" to true)
        // opened by one throw or the lesson in an early 4.0 build, with no finished game
        assertEquals(listOf(Offer.OPEN),open {Checkpoints(it,"hand-progress").save(obj("returning" to true,"released" to 1))})
        // an update from before 4.0
        assertEquals(listOf(Offer.OPEN),open {Checkpoints(it).save(kept(bots,mine))})
        assertEquals(listOf(Offer.LOCKED),open {Checkpoints(it).save(kept(bots))})
        assertEquals(listOf(Offer.LOCKED),open {Checkpoints(it,"preferences").save(obj("guest" to "Happy Hazel"))})
        assertEquals(listOf(Offer.LOCKED),open {})
    }
    /** What Home shows a new player: all of them locked, a paused one left out, a game under way to resume. */
    @Test fun aNewPlayerSeesEveryModeLocked()=temp {root->
        val locked=listOf(KubbMode.BASEBALL,KubbMode.POWER,KubbMode.SPEED).map {it to Offer.LOCKED}
        val order=listOf(KubbMode.BASEBALL,KubbMode.POWER,KubbMode.SPEED,KubbMode.MANY)
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        fun policy(vararg paused:String)=PublicModes(root).update(config().put("disabled",JSONArray(paused.toList())))
        Game(root).use {assertEquals(locked,it.offers())}
        policy("power")
        Game(root).use {assertEquals(locked-(KubbMode.POWER to Offer.LOCKED),it.offers())}
        policy()
        Game(root).use {g->
            g.startMode(KubbMode.POWER);g.home()
            assertEquals(locked.map {if(it.first==KubbMode.POWER)KubbMode.POWER to Offer.RESUME else it},g.offers())
            g.startMode(KubbMode.MANY);g.home()
            assertEquals(listOf(KubbMode.BASEBALL to Offer.LOCKED,KubbMode.POWER to Offer.RESUME,KubbMode.MANY to Offer.RESUME),g.offers())
        }
        // under way and paused: the way back stays
        policy("power")
        Game(root).use {assertTrue(KubbMode.POWER to Offer.RESUME in it.offers())}
        policy()
        // a finished game of Kubb opens them all, and they stay open
        Game(root).use {g->
            finishKubb(g)
            assertEquals(order.map {it to Offer.OPEN},g.offers())
        }
        Game(root).use {assertEquals(order.map {o->o to Offer.OPEN},it.offers())}
    }
    private fun finishKubb(g:Game) {
        g.backyard=g.backyard.copy(togo=false)
        g.play(false)
        assertEquals(Page.BOARD,g.page,g.error)
        g.session.act(obj("type" to "resign","side" to "A"))
        val until=System.currentTimeMillis()+20000
        while(g.page!=Page.END && System.currentTimeMillis()<until) {g.session.tick(5.0);Thread.sleep(2)}
        assertEquals(Page.END,g.page,g.session.kind+" "+g.error)
        g.home()
    }
    /** The picker as a new player has it: no click, key or controller starts a locked mode, and a
     *  finished game opens them with no restart. */
    @Test fun aLockedModeStartsNothing()=SwingUtilities.invokeAndWait {temp {root->
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        Game(root).use {g->
            for((w,h) in listOf(1280 to 800,880 to 600))for(language in listOf("en","de","fr")) {
                g.language.restoreGuest(language)
                val scene=ImageComposeScene(w,h,Density(1f)) {DesktopUI(g)}
                var time=System.nanoTime()
                fun render(name:String?=null)=repeat(if(name==null)1 else 4) {i->
                    time+=100_000_000
                    scene.render(time).use {
                        if(i==3 && name!=null)File("build/review/locked/$w-$language-$name.png").apply {parentFile.mkdirs()}
                            .writeBytes(it.encodeToData()!!.bytes)
                    }
                }
                /** Every page a press anywhere in the picker leads to. */
                fun reached():Set<Page> {
                    val pages=mutableSetOf<Page>()
                    fun look() {render();pages+=g.page;if(g.page!=Page.MODES) {g.home();g.push(Page.MODES);render()}}
                    g.home();g.push(Page.MODES);render()
                    for(y in 30 until h step 45) {
                        val at=Offset(w/2f,y.toFloat())
                        scene.sendPointerEvent(PointerEventType.Press,at,type=PointerType.Mouse,button=PointerButton.Primary)
                        scene.sendPointerEvent(PointerEventType.Release,at,type=PointerType.Mouse,button=PointerButton.Primary)
                        look()
                    }
                    for((next,go,source) in listOf(Triple(Control.DPAD,Control.SOUTH,Source.XBOX),Triple(Control.TAB,Control.ENTER,Source.KEYBOARD)))
                        for(steps in 1..7) {
                            repeat(steps) {g.press(Press(next,source,time/1e9,Direction.DOWN));render()}
                            g.press(Press(go,source,time/1e9))
                            look()
                        }
                    return pages
                }
                g.home();render("home")
                g.push(Page.MODES);render("picker")
                if(language=="en" && w==1280)assertEquals(setOf(Page.MODES,Page.PLAY),reached()) // Kubb and Back go home
                assertFalse(g.session.mode==Session.Mode.BACKYARD)
                scene.close()
            }
            g.language.restoreGuest("en")
            val scene=ImageComposeScene(1280,800,Density(1f)) {DesktopUI(g)}
            var time=System.nanoTime()
            fun render(name:String)=repeat(if(name=="opened")5 else 2) {time+=100_000_000;scene.render(time).use {
                File("build/review/locked/$name.png").writeBytes(it.encodeToData()!!.bytes)}}
            finishKubb(g)
            g.push(Page.MODES);render("opened")
            assertTrue(g.offers().all {it.second==Offer.OPEN} && g.offers().size==4)
            var opened=false
            for(y in 30 until 800 step 45) {
                val at=Offset(640f,y.toFloat())
                scene.sendPointerEvent(PointerEventType.Press,at,type=PointerType.Mouse,button=PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release,at,type=PointerType.Mouse,button=PointerButton.Primary)
                render("after")
                opened=opened || g.page==Page.BASEBALL
                if(g.page!=Page.MODES) {g.home();g.push(Page.MODES);render("after")}
            }
            assertTrue(opened,"an open mode is reached by the same press")
            scene.close()
        }
    }}
    /** A phone's width at the largest text: the pictures show the list from top to end. */
    @Test fun lockedModesFitAPhoneAtTheLargestText()=SwingUtilities.invokeAndWait {temp {root->
        Game(root).use {g->
            for(language in listOf("de","nl","fr")) {
                g.language.restoreGuest(language)
                g.home();g.push(Page.MODES)
                g.controls.source=Source.TOUCH
                val scene=ImageComposeScene(822,1830,Density(2f,2f)) {DesktopUI(g)}
                var time=System.nanoTime()
                fun render(name:String):Int {
                    var picture=0
                    repeat(6) {time+=100_000_000;scene.render(time).use {
                        val bytes=it.encodeToData()!!.bytes
                        // the paper alone: clouds move behind it
                        val paper=javax.imageio.ImageIO.read(bytes.inputStream())
                        picture=paper.getRGB(70,180,640,1540,null,0,640).contentHashCode()
                        File("build/review/locked/large-$language-$name.png").apply {parentFile.mkdirs()}.writeBytes(bytes)}}
                    return picture
                }
                val seen=mutableListOf(render("0"))
                for(i in 1..12) {
                    scene.sendPointerEvent(PointerEventType.Scroll,Offset(411f,900f),scrollDelta=Offset(0f,20f),type=PointerType.Mouse)
                    seen+=render("$i")
                }
                assertTrue(seen.distinct().size>2,"$language scrolls")
                assertEquals(seen[11],seen[12],"$language ends")
                scene.close()
            }
        }
    }}
    /** A new device, and an account that has played before. */
    @Test fun gamesOnTheAccountOpenTheModes() {
        val lists=listOf("","?variant=baseball","?variant=power","?variant=speed").map {"/api/account/games$it"}
        for(played in lists+"")temp {root->
            val asked=java.util.concurrent.atomic.AtomicInteger()
            MockWebServer().use {server->
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request:okhttp3.mockwebserver.RecordedRequest)=when {
                        request.path !in lists -> MockResponse().setBody("{}")
                        // the first ask fails: the next return asks again, until the account has a game
                        asked.incrementAndGet()==1 -> MockResponse().setResponseCode(503)
                        else -> MockResponse().setBody(if(request.path==played)"""{"games":[{"tag":"PLAY2345"}]}""" else """{"games":[]}""")
                    }
                }
                server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
                val http="http://127.0.0.1:${server.port}"
                runBlocking(Dispatchers.Main) {
                    Game(root,Endpoints(http,http.replace("http","ws"),http,true)).use {g->
                        fun returning()=Checkpoints(root,"hand-progress").read().optBoolean("returning")
                        g.refreshModes()
                        delay(200)
                        assertEquals(0,asked.get()) // a guest has no games to ask for
                        g.setAccount(obj("id" to "a"))
                        // Kubb's list first, then each mode's, until one has a game
                        val asks=if(played.isEmpty())1+lists.size else 2+lists.indexOf(played)
                        withTimeout(10000) {while(asked.get()<2){g.refreshModes();delay(20)}}
                        withTimeout(10000) {while(asked.get()<asks)delay(20)}
                        delay(200)
                        assertEquals(asks,asked.get())
                        g.refreshModes()
                        delay(300)
                        assertEquals(if(played.isEmpty())asks+lists.size else asks,asked.get())
                        assertEquals(played.isNotEmpty(),returning())
                    }
                    // kept: the next start offline has them open too
                    Game(root).use {assertEquals(if(played.isEmpty())Offer.LOCKED else Offer.OPEN,it.offers().first().second)}
                    if(played.isNotEmpty())Game(root,Endpoints("http://127.0.0.1:1","ws://127.0.0.1:1","http://127.0.0.1:1",true)).use {g->
                        assertEquals(Offer.OPEN,g.offers().first().second)
                    }
                }
            }
        }
    }
    /** A shipped app reads the policies of years to come. */
    @Test fun aLaterPolicyStillReads()=temp {root->
        val gates=PublicModes(root)
        fun list(vararg ids:String)=JSONArray(ids.toList())
        val later=config().put("public",list("baseball","croquet","power","power")).put("disabled",list("croquet","speed"))
            .put("beta",list("croquet","baseball")).put("season",obj("name" to "winter"))
        assertTrue(gates.update(later))
        for(read in listOf(gates,PublicModes(root))) {
            assertEquals(listOf(KubbMode.SPEED,KubbMode.MANY),paused(read))
            assertTrue(read.beta(KubbMode.BASEBALL));assertFalse(read.beta(KubbMode.POWER))
        }
        // labels never decide who plays
        for(beta in listOf(null,list(),JSONArray().put(7),"power")) {
            assertTrue(gates.update(config().put("beta",beta)),"$beta")
            assertFalse(gates.disabled(KubbMode.SPEED));assertFalse(gates.beta(KubbMode.POWER))
        }
        // a policy this app cannot read leaves the last one in place
        for(broken in listOf(config().put("disabled",null as Any?),obj()))
            assertFalse(gates.update(broken))
        assertFalse(PublicModes(root).disabled(KubbMode.SPEED))
    }
    @Test fun betaFollowsThePolicyAndPowerKeepsIts()=temp {root->
        fun title(mode:KubbMode)=Game(root).use {it.title(mode)}
        assertEquals("Power Kubb · Beta",title(KubbMode.POWER))
        assertEquals("Baseball Kubb",title(KubbMode.BASEBALL))
        PublicModes(root).update(config().put("beta",JSONArray(listOf("baseball"))))
        assertEquals("Power Kubb · Beta",title(KubbMode.POWER))
        assertEquals("Baseball Kubb · Beta",title(KubbMode.BASEBALL))
        assertEquals("King Race",title(KubbMode.SPEED))
    }
    @Test fun aWeekWithoutAThrow() {
        val header=obj("n" to 3,"seq" to 7,"claim" to 1000)
        fun offer(side:String?,observer:Boolean=false,seq:Int=7,mode:KubbMode=KubbMode.POWER)=
            TurnClaim.offered(mode,observer,side,3,seq,header)
        assertNull(offer(null))
        assertNull(offer("B",true))
        assertNull(offer("B",seq=8))
        assertNull(offer("B",mode=KubbMode.SPEED))
        assertNull(offer("B",mode=KubbMode.KUBB))
        EngineCatalog().use {catalog->
            val live=catalog.engine()
            live.call("new",modeOptions(live,KubbMode.POWER,"Happy Hazel","easy","club").put("seed",57))
            val hash=live.call("hash").str("hash")
            val claim=assertNotNull(offer("B"))
            assertNull(claim.packet(catalog,live,999,"desktop"))
            assertNull(offer("A")!!.packet(catalog,live,1000,"desktop"))
            val packet=assertNotNull(claim.packet(catalog,live,1000,"desktop"))
            assertTrue(packet.optBoolean("claim") && packet.optBoolean("over"))
            assertEquals(8,packet.getInt("seq"))
            val a=packet.getJSONObject("a")
            assertEquals("resign",a.str("type"))
            assertEquals("A",a.str("side"))
            assertFalse(a.has("now"))
            // No server acceptance: the original game still plays.
            assertEquals(hash,live.call("hash").str("hash"))
            assertEquals("throw",live.call("need").str("kind"))
            assertTrue(live.call("apply",a).optBoolean("ok"))
            assertEquals("over",live.call("need").str("kind"))
            assertEquals(packet.str("h"),live.call("hash").str("hash"))
        }
    }
    /** Before the throw for first is decided, the one who has not thrown can be ended too. */
    @Test fun aWeekWithoutTheThrowForFirst() {
        fun claim(side:String)=assertNotNull(TurnClaim.offered(KubbMode.BASEBALL,false,side,3,7,obj("n" to 3,"seq" to 7,"claim" to 1000)))
        EngineCatalog().use {catalog->
            val live=catalog.engine()
            live.call("new",modeOptions(live,KubbMode.BASEBALL,"Happy Hazel","easy","club").put("seed",57).put("togo",true).put("togoBlind",true))
            val need=live.call("need")
            assertEquals("togo",need.str("kind"))
            val hash=live.call("hash").str("hash")
            assertNull(claim("A").packet(catalog,live,999,"desktop"))
            val packet=assertNotNull(claim("A").packet(catalog,live,1000,"desktop"))
            val a=packet.getJSONObject("a")
            assertEquals("B",a.str("side"))
            assertTrue(a.optBoolean("now") && packet.optBoolean("over"))
            assertEquals(hash,live.call("hash").str("hash"))
            assertTrue(live.call("apply",a).optBoolean("ok"))
            assertEquals("over",live.call("need").str("kind"))
            assertEquals(packet.str("h"),live.call("hash").str("hash"))
            // a side that has thrown is not the one waited for
            val thrown=obj("kind" to "togo","thrown" to obj("B" to true))
            assertFalse(claim("A").due(1000,thrown))
            assertTrue(claim("B").due(1000,thrown))
        }
    }
    @Test fun disabledResumeCannotStart()=temp {root->
        val modes=PublicModes(root)
        modes.update(config())
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        val saved=Game(root).use {g->
            g.startMode(KubbMode.POWER)
            g.session.track.str("hash")
        }
        modes.update(config().put("disabled",JSONArray(listOf("power"))))
        Game(root).use {g->
            g.startMode(KubbMode.POWER,true)
            assertEquals(Page.BOARD,g.page)
            assertEquals(saved,g.session.engine.call("hash").str("hash"))
            g.startMode(KubbMode.POWER)
            assertEquals(Page.PLAY,g.page)
            assertEquals("This mode is currently unavailable.",g.error)
        }
    }
    @Test fun kidAndUnreleasedHandsNeverConsumeMilestones()=temp {root->
        val events=mutableListOf<Counts.Event>()
        var kid=true
        val progress=HandProgress(root,{!kid}){events+=it}
        progress.decision(true)
        progress.released(true)
        progress.finish(true)
        assertFalse(Checkpoints(root,"hand-progress").exists)
        kid=false
        EngineCatalog().use { catalog->
            val s=Session(catalog.engine())
            s.releasedBaton=progress::released
            s.open(Session.Mode.PRACTICE,obj("scene" to "day"))
            s.tap(1.0);s.tap(1.01)
            assertTrue(events.isEmpty())
            release(s,20.0)
            repeat(300) {if(s.busy)s.tick(.05)}
            assertEquals(listOf(Counts.Event.HAND_STARTED,Counts.Event.HIT_1),events)
        }
    }
    @Test fun exclusiveAnonymousCounts() {
        val expected=listOf(Counts.Event.HIT_1,Counts.Event.HIT_3,Counts.Event.HIT_6,Counts.Event.HIT_12)
        for(n in 1..13)temp {root->
            val counts=mutableListOf<Counts.Event>()
            fun new()=HandProgress(root){counts+=it}
            new().recognize(false)
            new().recognize(true)
            assertFalse(new().returning)
            repeat(2) {new().decision(it>0)}
            repeat(n-1) {new().released(false)}
            repeat(2) {new().released(true);new().finish(true)}
            assertTrue(new().returning)
            val bin=listOf(1,3,6,12).indexOfFirst {it>=n}
            assertEquals(listOfNotNull(Counts.Event.LESSON_DONE,Counts.Event.HAND_STARTED,
                expected.getOrNull(bin),Counts.Event.HAND_GAME_FINISHED),counts)
        }
    }
    private fun release(s:Session,t:Double) {
        assertTrue(s.ready,"${s.kind} ${s.variant.str("phase")} ${s.raceTime}")
        val timing=s.state.child("dial").getJSONObject("timing")
        val power=t+timing.num("back")/timing.num("descent")
        s.tap(t);s.tap(power);s.tap(power+(timing.num("back")+timing.num("stop"))/timing.num("sweep"))
    }
    private fun picture(g:Game,name:String,field:KubbMode?=null) {
        val scene=ImageComposeScene(1060,680,Density(1f)){ DesktopUI(g) }
        try {
            var time=System.nanoTime()
            repeat(4){scene.render(time.also {time+=100_000_000}).close()}
            scene.render(time).use { File("build/review/modes","$name.png").apply {
                parentFile.mkdirs()
                writeBytes(it.encodeToData()!!.bytes)
                if(field!=null)assertModeGround(this,field)
            }}
        } finally {scene.close()}
    }
    @Test fun raceResumeThroughFinal()=SwingUtilities.invokeAndWait {
        for(mode in listOf(KubbMode.SPEED,KubbMode.MANY))temp {root->
            val engines=EngineCatalog()
            Game(root,carried=engines).use {g->
                val s=g.session
                g.language.choose("de",g::persist)
                s.save={t->Checkpoints(root).save(t)}
                val opts=modeOptions(g.engine,mode,"Happy Hazel","easy","club").put("seed",57)
                s.open(Session.Mode.BACKYARD,opts)
                g.page=Page.BOARD
                s.tick(1.0)
                assertFalse(s.ready)
                s.tick(5.0)
                assertTrue(s.ready)
                assertEquals(if(mode==KubbMode.MANY)8 else 2,s.variant.child("lanes").length())
                picture(g,mode.name)
                release(s,10.0)
                assertTrue(s.track.items("log").isNotEmpty())
                val save=Checkpoints(root).read()
                val h=s.engine.call("hash").str("hash")
                s.open(Session.Mode.BACKYARD,save)
                assertEquals(h,s.engine.call("hash").str("hash"))
                var n=0
                while(s.kind!="over" && n<180) {
                    s.tick(4.0)
                    if(s.ready)release(s,20.0+n*10)
                    n++
                }
                assertEquals("over",s.kind)
                assertTrue(s.winner.isNotEmpty())
                assertEquals(Page.END,g.page)
                picture(g,"${mode.name}-final",mode)
                g.language.choose("es",g::persist)
                picture(g,"${mode.name}-spanish-final",mode)
                val t=s.track
                val hash=t.str("hash")
                g.engine.call("restore",obj("snap" to t.str("start"),"strict" to true))
                t.items("log").forEach {step->
                    val response=g.engine.call("apply",step.getJSONObject("a"))
                    assertTrue(response.optBoolean("ok"),response.str("why"))
                    assertEquals(step.str("h"),g.engine.call("hash").str("hash"))
                }
                assertEquals(hash,g.engine.call("hash").str("hash"))
                s.open(Session.Mode.REPLAY,t)
                s.speed=8
                repeat(12000) {if(!s.replayDone || s.busy)s.tick(.5)}
                assertTrue(s.replayDone,"$mode ${s.kind} ${s.busy} size=${t.items("log").size}")
                assertEquals(hash,g.engine.call("hash").str("hash"))
            }
        }
    }
    @Test fun earnedMoveAndReplay()=SwingUtilities.invokeAndWait {
        temp {root->
            Game(root,carried=EngineCatalog()).use {g->
                val s=g.session
                g.language.choose("sv",g::persist)
                s.save={}
                s.open(Session.Mode.BACKYARD,modeOptions(g.engine,KubbMode.POWER,"Happy Hazel","easy","club").put("seed",57),"easy")
                g.page=Page.BOARD
                release(s,1.0)
                repeat(300) {if(s.busy)s.tick(.05)}
                assertTrue(s.ready)
                val move=s.variant.items("moves").first {it.optBoolean("ok")}
                g.push(Page.MOVES)
                picture(g,"power")
                g.language.choose("es",g::persist)
                picture(g,"power-spanish")
                g.back()
                s.act(obj("type" to "variant","act" to "buy","move" to move.str("id"),"frame" to s.variant.str("frame")))
                assertTrue(s.variant.optBoolean("bought"),s.notice)
                picture(g,"power-move")
                s.act(obj("type" to "resign","side" to "A"))
                assertEquals(Page.END,g.page)
                picture(g,"power-final",KubbMode.POWER)
                val t=s.track
                s.open(Session.Mode.REPLAY,t)
                repeat(600) {if(!s.replayDone || s.busy)s.tick(.05)}
                assertTrue(s.replayDone)
                assertEquals(t.str("hash"),s.engine.call("hash").str("hash"))
            }
        }
    }
}
