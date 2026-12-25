package com.throwingwood.desktop

import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

/** A new player signs in by email on the desktop, makes a card, and is let into a mode's pitch. */
@OptIn(ExperimentalComposeUiApi::class,InternalComposeUiApi::class)
class PlayerCardTest {
    private val code="abcdefghjkmn"
    @Volatile private var card:JSONObject?=null
    @Volatile private var askedForCard=0
    @Volatile private var gift=false
    private val seen=java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val asked=java.util.concurrent.ConcurrentLinkedQueue<String>()
    private fun account()=obj("id" to "new-player","tag" to "#K7QM3RXT","email" to "kim@example.test","card" to (card ?: JSONObject.NULL))

    private inner class Site:okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request:RecordedRequest):MockResponse {
            val reply=MockResponse()
            asked.add(request.path!!)
            val data=if(gift && request.path=="/versions.json")
                obj("schema" to 1,"social" to obj("accounts" to true,"badges" to true,"emotes" to true,"chips" to true))
            else if(gift && request.path=="/api/account/news") obj("balance" to 1050,"news" to JSONArray(listOf(
                obj("id" to "test-chips","kind" to "gift","chips" to 1000,"title" to "A test gift","message" to "Enjoy."))))
            else if(gift && request.path=="/api/account/news/seen") { seen.add(request.body.readUtf8());obj() }
            else if("/api/pitches/list" in request.path!!)obj("pitches" to JSONArray(
                if("filter=yours" in request.path!!)listOf(obj("code" to code,"name" to "Quiet Quince","mode" to "invite","scene" to "day")) else emptyList<JSONObject>()))
            else when(request.path) {
                "/api/account/start","/api/account/signout" -> obj()
                "/api/account/verify" -> {
                    reply.addHeader("Set-Cookie","tw_session=new; Path=/; HttpOnly")
                    obj("account" to account(),"made" to true)
                }
                "/api/account/pitches" -> obj("pitches" to JSONArray(listOf(obj("code" to code,"name" to "Quiet Quince"),
                    obj("code" to "mnpqrstuvwxy","name" to "A mode's","variant" to "power"))))
                "/api/pitch/$code?variant=any" -> obj("pitch" to obj("code" to code,"name" to "Quiet Quince"))
                "/api/account" -> obj("account" to account())
                "/api/account/card" -> { card=JSONObject(request.body.readUtf8());obj("account" to account()) }
                "/api/account/card-token" -> { askedForCard++;return reply.setResponseCode(409).setBody("""{"error":"no-card"}""") }
                else -> return reply.setResponseCode(404).setBody("{}")
            }
            return reply.setBody(data.toString())
        }
    }

    private fun local(test:suspend CoroutineScope.(Game)->Unit) {
        val dir=Files.createTempDirectory("player-card").toFile()
        val server=MockWebServer().apply { dispatcher=Site();start(InetAddress.getByName("127.0.0.1"),0) }
        val url="http://127.0.0.1:${server.port}"
        try {
            runBlocking { withContext(Dispatchers.Main) {
                Game(dir,Endpoints(url,url.replace("http","ws"),url,true),true).use { test(it) }
            } }
        } finally { server.shutdown(); dir.deleteRecursively() }
    }

    private suspend fun ImageComposeScene.until(ready:()->Boolean)=withTimeout(10000) {
        while(!ready()) { render(System.nanoTime()).close();delay(20) }
    }
    private suspend fun ImageComposeScene.type(words:String) {
        val canvas=Canvas()
        for(c in words) {
            val e=KeyEvent(canvas,KeyEvent.KEY_TYPED,System.currentTimeMillis(),0,KeyEvent.VK_UNDEFINED,c)
            sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(Key(0),KeyEventType.Unknown,c.code,nativeEvent=e))
            render(System.nanoTime()).close()
            yield()
        }
        repeat(3) { render(System.nanoTime()).close();yield() }
    }
    private fun ImageComposeScene.click(x:Float,y:Float) {
        val canvas=Canvas()
        fun send(type:PointerEventType,id:Int)=sendPointerEvent(type,Offset(x,y),type=PointerType.Mouse,button=PointerButton.Primary,
            nativeEvent=MouseEvent(canvas,id,System.currentTimeMillis(),MouseEvent.BUTTON1_DOWN_MASK,x.toInt(),y.toInt(),1,false,MouseEvent.BUTTON1))
        send(PointerEventType.Press,MouseEvent.MOUSE_PRESSED)
        send(PointerEventType.Release,MouseEvent.MOUSE_RELEASED)
    }

    @Test fun enterSendsWhatWasTypedAndANewPlayerIsAskedForACard()=newPlayer(Source.KEYBOARD)
    @Test fun theSignInFieldsAreReadyToTypeInWithAMouseToo()=newPlayer(Source.MOUSE)
    private fun newPlayer(source:Source)=local { g ->
        g.controls.source=source
        g.push(Page.ACCOUNT)
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            scene.until { g.controls.submit!=null } // the email is ready to type as the page opens, and so is the code
            scene.type("kim@example.test")
            val email=assertNotNull(g.controls.submit)
            email() // what Main runs for Enter
            scene.until { !g.authenticating && g.controls.submit!=null && g.controls.submit!==email }
            scene.type("123456")
            assertNotNull(g.controls.submit)()
            scene.until { g.signed }
            assertEquals(Page.EDIT,g.page,"a new player has no card yet")
            g.saveCard("Kind Kapok","beach-kubb")
            scene.until { g.card.length()>0 }
            assertEquals("Kind Kapok",g.name,"others see the card's name")
            assertEquals("beach-kubb",g.face)
            assertEquals(Page.ACCOUNT,g.page)
            repeat(5) { scene.render(System.nanoTime()).close();delay(20) }
            assertEquals("new-player",g.linkCandidate,"Steam can still be linked")
            g.push(Page.BADGES)
            scene.until { g.linkCandidate==null }
        }
    }

    /** Chips we give are said, over the home only, and either button marks them seen for every device. */
    @Test fun aGiftIsShownOnTheHomeUntilItIsTaken()=local { g ->
        gift=true
        val login=assertNotNull(g.login)
        g.controls.source=Source.KEYBOARD
        g.setAccount(login.verify("kim@example.test","123456"))
        ImageComposeScene(880,600,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            scene.until { g.gift!=null && g.controls.select!=null }
            assertEquals(1050,g.giftBalance)
            g.push(Page.SETTINGS)
            assertNull(g.gift,"over the home only")
            g.back()
            assertNotNull(g.gift)
            g.back() // Esc: later
            assertNull(g.gift)
            assertEquals(Page.PLAY,g.page)
            scene.until { seen.isNotEmpty() }
            assertEquals("""{"ids":["test-chips"]}""",seen.single())
        }
    }

    @Test fun aModesPitchWaitsForTheCard()=local { g ->
        val record=obj("code" to code,"mode" to "invite","variant" to "baseball","scene" to "ballpark")
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("kim@example.test","123456"))
        g.enterBaseball(record)
        assertEquals(Page.EDIT,g.page,"asks for the card first")
        assertNull(g.pitch)
        g.back()
        assertEquals(Page.PLAY,g.page,"backing out joins nothing")
        g.saveCard("Kind Kapok","day-king")
        withTimeout(10000) { while(g.card.length()==0)delay(20) }
        assertNull(g.pitch)

        g.home();card=null;g.setAccount(login.player())
        g.enterBaseball(record)
        g.saveCard("Kind Kapok","day-king")
        withTimeout(10000) { while(g.pitch==null)delay(20) }
        assertEquals(code,g.pitch?.code,"saving goes on to the pitch")
        assertEquals(Page.LOBBY,g.page)
    }

    /** A match keeps for a week, and an app that was closed has not kept the code. */
    @Test fun aSignedInPlayerFindsTheirPitchesAgain()=local { g ->
        card=obj("name" to "Kind Kapok","king" to "day-king")
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("kim@example.test","123456"))
        g.push(Page.PITCHES)
        ImageComposeScene(1280,720,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            suspend fun settle(name:String)=repeat(5) { scene.look(name);delay(20) }
            settle("pitches")
            scene.click(1078f,200f) // Yours
            scene.until { asked.any {"filter=yours" in it} && !g.busy }
            settle("yours")
            scene.click(190f,345f) // its row: the pitch's card
            scene.until { "/api/pitch/$code?variant=any" in asked && !g.busy }
            settle("card")
            scene.click(849f,684f) // OPEN
            scene.until { g.pitch!=null }
            assertEquals(code,g.pitch?.code)
        }
    }
    private fun ImageComposeScene.look(name:String)=render(System.nanoTime()).use {
        java.io.File("build/review/player-card","$name.png").apply {parentFile.mkdirs();writeBytes(it.encodeToData()!!.bytes)}
    }

    /** A friend's code has letters that play the game (W, A, S, D, R, F, Q, E): in the search they are letters. */
    @Test fun aPitchCodeCanBeTyped()=local { g ->
        val keyboard=Keyboard()
        val canvas=Canvas()
        g.push(Page.PITCHES)
        ImageComposeScene(1280,720,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            suspend fun settle()=repeat(5) { scene.render(System.nanoTime()).close();delay(20) }
            /** As the window hands a key on: to the game's keys, then, if they leave it, to the page. */
            suspend fun key(code:Int,letter:Char?=null) {
                fun event(id:Int)=KeyEvent(canvas,id,System.currentTimeMillis(),0,code,letter ?: KeyEvent.CHAR_UNDEFINED)
                g.keys(event(KeyEvent.KEY_PRESSED),keyboard)
                if(letter!=null)scene.type("$letter")
                g.keys(event(KeyEvent.KEY_RELEASED),keyboard)
                settle()
            }
            settle()
            g.controls.source=Source.MOUSE
            scene.click(350f,200f) // the search
            settle()
            assertNotNull(g.controls.typing,"the search has the focus")
            for(c in code)key(KeyEvent.getExtendedKeyCodeForChar(c.code),c)
            assertEquals(Source.MOUSE,g.controls.source,"nothing was pressed in the game")
            key(KeyEvent.VK_ENTER)
            scene.until { "/api/pitch/$code?variant=any" in asked && !g.busy }
            settle();scene.look("typed")
            scene.click(849f,684f) // OPEN
            scene.until { g.pitch!=null }
            assertEquals(code,g.pitch?.code)
        }
    }

    @Test fun aSignedInPlayerWithNoSignalIsNotAGuest()=local { g ->
        gift=true // the site has accounts
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("kim@example.test","123456"))
        withTimeout(10000) { while(!g.enabled("accounts"))delay(20) }
        g.setAccount(null)
        assertTrue(g.api.signedIn,"as after a start with no signal: the account is not heard")
        assertFalse(g.asksGuest())
        login.signOut()
        assertTrue(g.asksGuest())
    }

    @Test fun signedOutWhileEditingTheCardIsHome()=local { g ->
        val login=assertNotNull(g.login)
        g.setAccount(login.verify("kim@example.test","123456"))
        g.push(Page.ACCOUNT);g.push(Page.EDIT)
        g.setAccount(null)
        assertEquals(Page.PLAY,g.page,"the card has nobody's to edit")
    }

    @Test fun theMouseStepsArcAndTiltWithoutThrowing()=local { g ->
        g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1))
        g.page=Page.BOARD
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            scene.until { g.session.ready }
            fun arc()=g.session.control("arc").value
            fun tilt()=g.session.control("tilt").value
            val from=arc() to tilt()
            scene.click(1095f,765f) // the right half of ARC
            assertTrue(arc()>from.first)
            scene.click(1010f,765f)
            assertEquals(from.first,arc())
            scene.click(1240f,765f)
            assertTrue(tilt()>from.second)
            assertEquals(TimedThrow.Phase.THROW,g.session.stroke.phase,"no throw began")
            scene.click(1150f,705f)
            assertEquals(TimedThrow.Phase.POWER,g.session.stroke.phase)
        }
    }

    /** As the pitch server sends a member (PROTOCOL.md "What others see"). */
    @Test fun aFriendsKingIsTheirOwn() {
        fun member(card:JSONObject?)=obj("id" to "m","me" to obj("name" to "Kind Kapok")).apply { if(card!=null)put("card",card) }
        assertEquals("Art/avatars/neon-kubb-b-256.png",memberFace(member(obj("name" to "Kind Kapok","king" to "neon-kubb-b"))))
        assertEquals("Art/avatars/beach-king-256.png",memberFace(member(obj("king" to "beach"))))
        assertEquals("Art/avatars/day-king-256.png",memberFace(member(null)))
    }

    /** The parts over the board follow it: Power's moves are a button only while a throw is the player's. */
    @Test fun powersMovesGoOnceTheBatonIsThrown()=local { g ->
        g.session.open(Session.Mode.BACKYARD,modeOptions(g.engine,KubbMode.POWER,"Happy Hazel","easy","club").put("seed",57))
        g.page=Page.BOARD
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            suspend fun paper():Boolean {
                repeat(10) { scene.render(System.nanoTime()).close();delay(20) }
                return scene.render(System.nanoTime()).use { org.jetbrains.skia.Bitmap.makeFromImage(it).getColor(20,150)==0xFFF7F0DE.toInt() }
            }
            scene.until { g.session.ready }
            assertTrue(paper(),"a button")
            val dial=g.session.state.child("dial")
            val power=(dial.num("powerHi")+dial.num("powerLo"))/2
            val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
            for(time in listOf(10.0,10+power/90,10+power/90+(power+stop)/400))g.press(Press(Control.SPACE,Source.KEYBOARD,time))
            assertFalse(g.session.ready)
            assertFalse(paper(),"a plate, once the baton is thrown")
        }
    }
}
