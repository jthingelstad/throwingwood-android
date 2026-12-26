package com.throwingwood.desktop

import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

/** The Pitches tab on the desktop: the list, a search, and a pitch's card over it. */
class PitchesTest {
    private val asked=CopyOnWriteArrayList<String>()
    private fun pitch(code:String,name:String)=obj("code" to code,"name" to name,"scene" to "day","players" to 1,"games" to 3)
    private val site=object:Dispatcher() {
        override fun dispatch(request:RecordedRequest):MockResponse {
            val path=request.path.orEmpty().removePrefix("/api/")
            asked+=path
            val data=when {
                path.startsWith("pitches/list?filter=all&q=&level=beginner&cursor=two") -> obj("pitches" to JSONArray(listOf(pitch("bbbbcccc","Second"),pitch("ccccdddd","Third"))))
                path=="pitches/list?filter=all&q=&level=beginner" -> obj("pitches" to JSONArray(listOf(pitch("aaaabbbb","First"),pitch("bbbbcccc","Second"))),"next" to "two")
                path.startsWith("pitches/list?filter=broken") -> return MockResponse().setResponseCode(503).setBody("{}")
                path.startsWith("pitches/list?filter=house") -> obj("pitches" to JSONArray(listOf(pitch("hhhhkkkk","Clubhouse Green").put("house",true))))
                path.startsWith("pitches/list") -> obj("pitches" to JSONArray())
                path.startsWith("pitch/ccccdddd") || path.startsWith("pitch/ddddeeee") -> obj("pitch" to pitch(path.substring(6,14),"Third"))
                path=="account/games" -> obj("games" to JSONArray(listOf(obj("tag" to "PLAY2345"))))
                path.startsWith("tag/ABCD2345") -> obj("kind" to "pitch","pitch" to pitch("ccccdddd","Third"))
                path.startsWith("tag/PLAYER22") -> obj("kind" to "player","player" to obj("name" to "Kind Kapok"))
                else -> return MockResponse().setResponseCode(404).setBody("{}")
            }
            return MockResponse().setBody(data.toString())
        }
    }
    private fun local(session:String?=null,test:suspend (Game)->Unit) {
        val dir=Files.createTempDirectory("pitches").toFile()
        val vault=object:Credentials {
            private val values=mutableMapOf<String,String?>("account" to session)
            override fun read(key:String)=values[key]
            override fun put(key:String,value:String?) {values[key]=value}
        }
        val server=MockWebServer().apply { dispatcher=site;start(InetAddress.getByName("127.0.0.1"),0) }
        try {
            val http="http://127.0.0.1:${server.port}"
            runBlocking { withContext(Dispatchers.Main) { Game(dir,Endpoints(http,http.replace("http","ws"),http,true),true,localCredentials=vault).use { test(it) } } }
        } finally { server.shutdown();dir.deleteRecursively() }
    }
    private suspend fun until(check:()->Boolean)=withTimeout(20_000) { while(!check())delay(10) }
    private fun Game.names()=pitches.items("pitches").map {it.str("name")}

    @Test fun theTabListsPitchesAndTheNextPageAddsNoneTwice()=local {g->
        g.tab(Page.PITCHES)
        until { g.names().size==2 && !g.busy }
        g.listPitches(cursor=g.pitches.str("next"))
        until { g.names().size==3 }
        assertEquals(listOf("First","Second","Third"),g.names())
    }

    @Test fun aTagOpensThePitchsCard()=local {g->
        g.tab(Page.PITCHES)
        until { g.names().isNotEmpty() && !g.busy }
        fun shut() {g.back();assertEquals(Page.PITCHES,g.page)}
        g.findPitch("#abcd2345")
        until { g.page==Page.PITCH }
        shut()
        g.findPitch("#PLAYER22")
        until { g.over!=null }
        g.back()
        assertNull(g.over);assertEquals(Page.PITCHES,g.page)
        g.findPitch("#short")
        assertEquals("Check the tag.",g.error)
    }

    /** A typed code goes where its link does; one no pitch has says so and stays. */
    @Test fun aTypedCodeOpensItsPitch()=local {g->
        g.tab(Page.PITCHES)
        until { g.names().isNotEmpty() && !g.busy }
        g.findPitch("k7q2xbm49hft")
        until { asked.any { "filter=house" in it } && !g.busy }
        assertEquals("",g.error);assertEquals(Page.PITCHES,g.page)
        g.findPitch("DDDDEEEE")
        until { g.page==Page.LOBBY }
        assertEquals("ddddeeee",g.pitch?.code)
        g.home()
        g.findPitch("https://play.throwingwood.com/p/ccccdddd")
        until { g.page==Page.LOBBY }
        assertEquals("ccccdddd",g.pitch?.code)
    }

    /** A code typed in whole is offered as a pitch; a name that could be one is searched for. */
    @Test fun aWholeCodeIsReadAsItIsTyped() {
        assertEquals("k7q2xbm49hft",madeCode("K7Q2 XBM4 9HFT"))
        assertNull(madeCode("sunny bay"));assertNull(madeCode("backyard 2"));assertNull(madeCode(""))
    }

    private fun moved(g:Game)=true.also { g.controls.focus?.invoke(FocusDirection.Next) }
    @OptIn(InternalComposeUiApi::class)
    @Test fun enterInTheSearchFieldFindsAPitch()=local {g->
        g.controls.source=Source.KEYBOARD
        g.tab(Page.PITCHES)
        ImageComposeScene(1280,800,Density(1f),Dispatchers.Main) { DesktopUI(g) }.use { scene ->
            fun draw()=scene.render(System.nanoTime()).close()
            suspend fun wait(check:()->Boolean)=until { draw();check() }
            wait { g.names().isNotEmpty() && !g.busy }
            assertNull(g.controls.submit)
            wait { g.controls.submit!=null || !moved(g) }
            val keys=Keyboard()
            val pane=Canvas()
            fun key(id:Int,code:Int,char:Char)=KeyEvent(pane,id,System.currentTimeMillis(),0,code,char)
            for(c in "maple") {
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(Key(0),KeyEventType.Unknown,c.code,
                    nativeEvent=key(KeyEvent.KEY_TYPED,KeyEvent.VK_UNDEFINED,c)))
                draw();yield()
            }
            assertTrue(g.keys(key(KeyEvent.KEY_PRESSED,KeyEvent.VK_ENTER,'\n'),keys))
            wait { asked.any { "q=maple" in it } }
            g.home()
            wait { g.controls.submit==null } // Enter is the menu's again once the field is gone
        }
    }

    @Test fun aNameIsSearchedAsWritten()=local {g->
        g.tab(Page.PITCHES)
        g.findPitch("kind & quiet")
        until { asked.any { "q=kind+%26+quiet" in it } }
        until { !g.busy }
        assertNull(g.over);assertEquals("",g.error)
    }

    /** A house has no card: its code goes to its lobby. */
    @Test fun aHousesCodeOpensItsLobby()=local {g->
        g.tab(Page.PITCHES)
        g.findPitch("hhhhkkkk")
        until { g.page==Page.LOBBY }
        assertEquals("",g.error)
        assertEquals("hhhhkkkk",g.pitch?.code)
    }
    /** YOUR GAMES asks for them first: nothing else has. */
    @Test fun yourGamesComeWithTheirPage()=local("tw_session=local") {g->
        g.tab(Page.PITCHES)
        g.openGames()
        until { g.page==Page.GAMES }
        assertEquals(listOf("PLAY2345"),g.games.items("games").map {it.str("tag")})
    }
    /** A guest's are on this device: the page opens at once, and no account is asked for. */
    @Test fun aGuestsGamesAreThisDevices()=local {g->
        g.guestGames!!.keep(obj("kind" to "device","uuid" to "a","won" to true))
        g.tab(Page.PITCHES)
        g.openGames()
        assertEquals(Page.GAMES,g.page)
        assertEquals(listOf("a"),g.guestGames!!.today().map {it.str("uuid")})
        assertFalse(asked.any {it.startsWith("account/games")})
    }
    /** A list that cannot be read says so on the page, and not over it. */
    @Test fun aListThatCannotBeReadSaysSo()=local {g->
        g.listPitches(filter="broken")
        until { asked.any {"filter=broken" in it} && !g.busy }
        assertEquals("",g.error)
        g.listPitches()
        until { g.names().size==2 }
    }
    /** A typed code is a house's whichever of its copies the list names. */
    @Test fun aHousesCodeIsAnyOfItsCopies() {
        assertTrue(PitchList.sameHouse("kubbhaus2beg24","kubbhaus2beg"))
        assertTrue(PitchList.sameHouse("kubbhaus2beg","kubbhaus2beg25"))
        assertFalse(PitchList.sameHouse("kubbhaus2cub","kubbhaus2beg"))
        assertFalse(PitchList.sameHouse("kubbhaus2beg","kubbhaus2beg2"))
    }
}
