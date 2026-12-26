package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.Checkpoints
import com.throwingwood.renderer.TimedThrow
import kotlinx.coroutines.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

/** Steam Input against the scripted client: what the player's bindings send, and what they are called. */
class SteamInputTest {
    private var now=10.0
    private var context=Context.MENU
    private val got=mutableListOf<Press>()
    private fun opened():Steam {
        SteamStub.reset(running=true)
        return assertNotNull(Steam.open(SteamStub.bridge))
    }
    private fun SteamInput.step(seconds:Double=.004):List<Press> {
        now+=seconds
        got.clear()
        poll(now,{ context },got::add)
        return got.toList()
    }

    @Test fun sdlKeepsTheControllersUntilSteamHasThemAndTheActions()=opened().use { steam ->
        val input=steam.input
        input.step()
        assertFalse(input.active,"no controller")
        SteamStub.connect(1,3)
        SteamStub.press(1,"select",true)
        assertEquals(emptyList(),input.step())
        assertFalse(input.active,"Steam has not loaded game_actions.vdf")
        assertNull(input.glyphs)
        SteamStub.know()
        assertEquals(listOf(Control.SOUTH),input.step().map { it.control })
        assertTrue(input.active)
        SteamStub.connect(1,3,false)
        input.step()
        assertFalse(input.active)
        assertNull(input.glyphs)
    }

    @Test fun everyActionIsItsControlInItsSet()=opened().use { steam ->
        SteamStub.know()
        SteamStub.connect(1,0)
        for((set,entries) in SteamActions.sets) {
            context=if(set==SteamActions.Set.MENUS) Context.MENU else Context.PITCH
            steam.input.step(1.0)
            assertEquals(set.id,SteamStub.active(1))
            for(e in entries) if(e.kind==SteamActions.Kind.BUTTON) {
                SteamStub.press(1,e.name,true)
                assertEquals(listOf(Press(e.control,Source.XBOX,now+.004,e.direction)),steam.input.step(),"${set.id}.${e.name}")
                assertEquals(emptyList(),steam.input.step(),"${e.name} is one press while it is held")
                SteamStub.press(1,e.name,false)
                assertEquals(emptyList(),steam.input.step())
            } else for((x,y,direction) in listOf(Triple(1f,0f,Direction.RIGHT),Triple(-1f,0f,Direction.LEFT),
                    Triple(0f,1f,Direction.UP),Triple(0f,-1f,Direction.DOWN))) {
                SteamStub.tilt(1,e.name,x,y)
                assertEquals(listOf(e.control to direction),steam.input.step().map { it.control to it.direction },e.name)
                SteamStub.tilt(1,e.name,0f,0f)
                assertEquals(emptyList(),steam.input.step())
            }
        }
    }

    @Test fun directionsRepeatAndButtonsDoNot()=opened().use { steam ->
        SteamStub.know()
        SteamStub.connect(1,0)
        steam.input.step()
        SteamStub.press(1,"down",true)
        assertEquals(1,steam.input.step().size)
        assertEquals(listOf(true),steam.input.step(.35).map { it.repeat })
        SteamStub.press(1,"down",false)
        assertEquals(emptyList(),steam.input.step())
        assertEquals(emptyList(),steam.input.step(1.0))
        SteamStub.press(1,"select",true)
        assertEquals(1,steam.input.step().size)
        assertEquals(emptyList(),steam.input.step(1.0))
    }

    @Test fun theButtonThatChosePlayDoesNotThrow()=opened().use { steam ->
        SteamStub.know()
        SteamStub.connect(1,0)
        steam.input.step()
        SteamStub.press(1,"select",true)
        assertEquals(1,steam.input.step().size)
        // The pitch opens with A still down. Steam reports the new set's action a moment late.
        context=Context.PITCH
        assertEquals(emptyList(),steam.input.step())
        SteamStub.press(1,"throw",true)
        assertEquals(emptyList(),steam.input.step())
        assertEquals(emptyList(),steam.input.step(1.0))
        SteamStub.press(1,"throw",false)
        assertEquals(emptyList(),steam.input.step())
        SteamStub.press(1,"throw",true)
        assertEquals(listOf(Control.SOUTH),steam.input.step().map { it.control })
    }

    private fun bindDeck() {
        SteamStub.bind(1,"throw","A","R2")
        SteamStub.bind(1,"select","A")
        SteamStub.bind(1,"back","B")
        SteamStub.bind(1,"view","Y")
        SteamStub.bind(1,"moves","X")
        SteamStub.bind(1,"menu","☰")
        SteamStub.bind(1,"target_previous","L1")
        SteamStub.bind(1,"target_next","R1")
        SteamStub.bind(1,"previous","L1")
        SteamStub.bind(1,"next","R1")
        SteamStub.bind(1,"aim","L")
        SteamStub.bind(1,"stand","R")
        SteamStub.bind(1,"move","L")
    }

    @Test fun theLabelsAreTheDecksAndFollowARebinding()=opened().use { steam ->
        SteamStub.know("/steam")
        SteamStub.connect(1,3)
        context=Context.PITCH
        steam.input.step()
        assertEquals(Source.STEAM_DECK.glyphs,steam.input.glyphs,"nothing bound: the Deck's own labels")
        bindDeck()
        steam.input.step(1.1)
        val g=assertNotNull(steam.input.glyphs)
        assertEquals(Source.STEAM_DECK.glyphs,g.copy(pictures=emptyMap()))
        assertEquals("A / R2",g.throws)
        assertEquals(listOf("/steam/L1.png","/steam/R1.png"),g.pictures["L1 R1"])
        assertEquals(listOf("/steam/L.png"),g.pictures["L"])
        SteamStub.bind(1,"throw","R4")
        steam.input.step(1.1)
        assertEquals("R4",steam.input.glyphs!!.throws)
        assertEquals("R4",steam.input.glyphs!!.south)
        context=Context.MENU
        steam.input.step()
        assertEquals("A",steam.input.glyphs!!.south,"a menu names its own select")
        assertEquals("R4",steam.input.playing!!.throws,"How to throw is a menu page about the pitch")
        assertEquals("",steam.input.playing!!.trigger,"one button throws, so there is no other to name")
    }

    @Test fun theLastPadUsedNamesTheButtons()=opened().use { steam ->
        SteamStub.know()
        SteamStub.connect(1,3)
        SteamStub.connect(2,1)
        steam.input.step()
        assertEquals("A",steam.input.glyphs!!.south)
        SteamStub.press(2,"select",true)
        assertEquals(listOf(Source.PLAYSTATION),steam.input.step().map { it.source })
        assertEquals("×",steam.input.glyphs!!.south)
        SteamStub.connect(2,1,false)
        steam.input.step()
        assertEquals("A",steam.input.glyphs!!.south)
    }

    /** The real window: Home to the pitch and one timed throw, on a Deck, with Steam's pictures in the hints. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun aDeckPlaysFromHomeToAThrow():Unit=runBlocking { withContext(Dispatchers.Main) { opened().use { steam ->
        val dir=Files.createTempDirectory("steam-input").toFile()
        val art=File(dir,"art").apply { mkdirs() }
        val magenta=Color(255,0,255)
        for(name in listOf("A","B","Y","☰","L1","R1","L","R")) ImageIO.write(BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB).apply {
            createGraphics().apply { color=magenta;fillOval(0,0,64,64);dispose() }
        },"png",File(art,"$name.png"))
        SteamStub.know(art.path)
        SteamStub.connect(1,3)
        bindDeck()
        try {
            Checkpoints(File(dir,"game"),"hand-taught").save(obj("handTaught" to true))
            Game(File(dir,"game")).use { g ->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun draw(name:String?=null):BufferedImage {
                    var last:BufferedImage?=null
                    repeat(5) { i ->
                        time+=50_000_000
                        scene.render(time).use { if(i==4)last=ImageIO.read(it.encodeToData()!!.bytes.inputStream()) }
                    }
                    if(name!=null)ImageIO.write(last!!,"png",File("build/review/steam/$name.png").apply { parentFile.mkdirs() })
                    return last!!
                }
                fun round()=controllers(g,steam.input,null)
                fun tap(action:String) {
                    SteamStub.press(1,action,true);round()
                    SteamStub.press(1,action,false);round()
                }
                try {
                    draw();round()
                    tap("up");draw()
                    assertEquals(Source.STEAM_DECK,g.controls.source)
                    assertEquals("menus",SteamStub.active(1))
                    g.practice();draw();round()
                    assertEquals("game",SteamStub.active(1))
                    // over the hand that opened the set, then the three taps of one button
                    delay(200);round()
                    val pitch=draw("deck-pitch")
                    fun pictured(xs:IntRange,ys:IntRange)=xs.any { x -> ys.any { y -> pitch.getRGB(x,y)==magenta.rgb } }
                    assertTrue(pictured(1018..1262,670..714),"Steam's picture is on THROW")
                    assertTrue(pictured(490..535,10..45),"Steam's picture is on MENU")
                    assertTrue(pictured(543..630,30..60),"Steam's picture is on VIEW")
                    assertEquals(TimedThrow.Phase.THROW,g.session.stroke.phase)
                    tap("throw")
                    assertEquals(TimedThrow.Phase.POWER,g.session.stroke.phase)
                    draw("deck-power")
                    tap("menu");round()
                    assertEquals(Page.MENU,g.page)
                    assertEquals("menus",SteamStub.active(1))
                    draw("deck-menu")
                    SteamStub.bind(1,"throw","R4")
                    delay(1100);round()
                    g.push(Page.GUIDE);round()
                    draw("deck-guide")
                    Unit
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    } } }
}
