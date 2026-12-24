package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.*
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class HandWindowTest {
    @Test fun pilotLanguagesFallbackAndPlurals() {
        val es=Messages("es-MX")
        assertEquals("LANZAR",es("timedHand.throw"))
        assertEquals("LANZAR",Messages("ES_419")("timedHand.throw"))
        assertEquals("POTENCIA",es("timedHand.power"))
        assertEquals("SOLTAR",es("timedHand.release"))
        assertEquals("1 carrera",es("baseball.runs","count" to 1))
        assertEquals("0 carreras",es("baseball.runs","count" to 0))
        assertEquals("5 carreras",es("baseball.runs","count" to 5))
        assertEquals("Compartir {name}",Messages("es-ES")("sharePitch.title","name" to "{name}"))
        val sv=Messages("sv-SE")
        assertEquals("Tryck på KASTA. Följ spetsen.",sv("timedHand.ready"))
        assertEquals("Slutresultat, 0 mot 5",sv("baseball.final","a" to 0,"b" to 5))
        assertEquals("RELEASE",Messages("fi-FI")("timedHand.release"))
        assertEquals("0 runs",Messages("en")("baseball.runs","count" to 0))
        assertEquals("1 run",Messages("en")("baseball.runs","count" to 1))
        val de=Messages("de-AT")
        assertEquals("Drücke KRAFT, um nach vorn zu schwingen.",de("timedHand.set"))
        assertEquals("1 Run",de("baseball.runs","count" to 1))
        assertEquals("0 Runs",de("baseball.runs","count" to 0))
        assertEquals("5 Runs",de("baseball.runs","count" to 5))
        assertEquals("Das hat nicht geklappt. Versuche es gleich noch einmal.",de("active.failed"))
        assertEquals("That did not work. Try again in a moment.",Messages("ar")("active.failed"))
        val missing=Messages("sv-SE",mapOf("timedHand.gold" to mapOf("en" to mapOf("other" to "Gold"))))
        assertEquals("Gold",missing("timedHand.gold"))
    }

    @Test fun resizeAcrossGuidedMarksWithHeldSpaceAndControllerRepeat() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("throw-hand").toFile()
        try {
            Game(dir).use { g ->
                val s=g.session
                g.page=Page.BOARD
                s.open(Session.Mode.PRACTICE,level="easy",guided=true)
                // Supply just the 4.x dial to the real window. The installed engine stays on 3.x.
                val dial=s.state.child("dial").put("deadDeg",30).put("timing",obj(
                    "back" to 104.02593552449795,"stop" to 40,"descent" to 54,"sweep" to 240,
                    "powerLo" to 97.02593552449795,"powerHi" to 111.02593552449795,
                    "releaseLo" to 26,"releaseHi" to 54))
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                val origin=System.currentTimeMillis()-10000
                var clock=System.nanoTime()
                fun render(name:String) {
                    repeat(4) { i ->
                        clock+=100_000_000
                        scene.render(clock).use {
                            if(i==3)File("build/review/hand",name+".png").apply {
                                parentFile.mkdirs()
                                writeBytes(it.encodeToData()!!.bytes)
                            }
                        }
                    }
                }
                val keyboard=Keyboard()
                fun key(id:Int,ms:Int) {
                    keyboard.dispatch(KeyEvent(Canvas(),id,origin+ms,0,KeyEvent.VK_SPACE,KeyEvent.CHAR_UNDEFINED),g::press){}
                }
                try {
                    render("aim")
                    key(KeyEvent.KEY_PRESSED,1000)
                    render("power")
                    key(KeyEvent.KEY_PRESSED,3400)
                    key(KeyEvent.KEY_RELEASED,3450)
                    assertEquals(TimedThrow.Phase.POWER,s.stroke.phase)
                    scene.constraints=Constraints.fixed(800,480)
                    render("resized")
                    assertEquals(-104.02593552449795,s.stroke.arm(eventSeconds(origin+3490)),1e-9)
                    g.press(mouse(origin+3500))
                    g.press(Press(Control.SOUTH,Source.XBOX,eventSeconds(origin+4580),repeat=true))
                    scene.layoutDirection=LayoutDirection.Rtl
                    render("release")
                    assertEquals(TimedThrow.Phase.RELEASE,s.stroke.phase)
                    val hand=assertNotNull(s.stroke.frame(eventSeconds(origin+4700),dial)).child("hand")
                    assertEquals(104.02593552449795,hand.num("back"),1e-9)
                    assertEquals(40.0,hand.num("stop"),1e-9)
                    assertTrue(g.error.isBlank(),g.error)
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }
}
