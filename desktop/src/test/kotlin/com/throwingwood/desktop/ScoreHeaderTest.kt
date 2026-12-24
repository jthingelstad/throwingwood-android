package com.throwingwood.desktop

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.renderer.*
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*
import org.jetbrains.skia.Bitmap
import org.json.JSONObject

@OptIn(ExperimentalComposeUiApi::class)
class ScoreHeaderTest {
    // a 320 dp phone, less the board's margins
    private val WIDTH=296

    @Test fun `a pitch names the computer's side by its level`() {
        assertEquals("Club Bot", shownSide("Computer","club"))
        assertEquals("Computer", shownSide("Computer",null))
        assertEquals("Peppy Cypress", shownSide("Peppy Cypress","club"))
    }

    /** Team A was named whenever a kubb was raised or placed, also on the other side's turn to. */
    @Test fun `the header names the side that raises`() {
        val named=mutableSetOf<String>()
        val dir=Files.createTempDirectory("tw-raises").toFile()
        try {
            SwingUtilities.invokeAndWait {
                Game(dir).use { g ->
                    val s=g.session
                    s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1).put("cpu","none"))
                    g.page=Page.BOARD
                    repeat(300) {
                        if(named.size==2)return@repeat
                        when {
                            s.busy -> repeat(2000) { if(s.busy)s.tick(.08) }
                            s.kind=="raise" -> {
                                assertFalse(s.need.has("setup"))
                                assertEquals(s.need.getString("side"),hudSide(s.need))
                                named+=hudSide(s.need)
                                s.act(JSONObject().put("type","raise"))
                            }
                            s.kind=="punish" -> s.act(JSONObject().put("type","punish").put("x",s.cursor!!.getDouble("x")).put("y",s.cursor!!.getDouble("y")))
                            s.ready -> {
                                assertEquals(s.need.getJSONObject("setup").getString("side"),hudSide(s.need))
                                val dial=s.state.getJSONObject("dial")
                                val power=(dial.getDouble("powerHi")+dial.getDouble("powerLo"))/2
                                val stop=(dial.getDouble("releaseHi")+dial.getDouble("releaseLo"))/2
                                for(t in listOf(10.0,10+power/90,10+power/90+(power+stop)/400))
                                    g.press(com.throwingwood.input.Press(com.throwingwood.input.Control.SOUTH,com.throwingwood.input.Source.XBOX,t))
                            }
                        }
                    }
                }
            }
        } finally { dir.deleteRecursively() }
        assertEquals(setOf("A","B"),named)
    }

    /** On a small phone, or one with a larger Display size, each side's fifth kubb was cut off. */
    @Test fun `every standing kubb shows on a narrow phone`() {
        val dir=Files.createTempDirectory("tw-header").toFile()
        try {
            SwingUtilities.invokeAndWait {
                Game(dir).use { g ->
                    g.session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1))
                    var gold=Color.Unspecified
                    var violet=Color.Unspecified
                    val scene=ImageComposeScene(WIDTH,300,Density(1f)) {
                        gold=Gold;violet=Lilac
                        Score(g,Modifier.fillMaxWidth(),false,false)
                    }
                    try {
                        val image=Bitmap.makeFromImage(scene.render())
                        // blocks of a side's colour on one line of the card, between the two faces
                        fun kubbs(color:Color)=(0 until 60).maxOf { y ->
                            (51..WIDTH-106).count { x ->
                                image.getColor(x,y)==color.toArgb() && image.getColor(x-1,y)!=color.toArgb()
                            }
                        }
                        assertEquals(5 to 5,kubbs(gold) to kubbs(violet))
                    } finally { scene.close() }
                }
            }
        } finally { dir.deleteRecursively() }
    }
}
