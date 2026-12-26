package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import java.nio.file.Files
import kotlin.test.*

/** X on a controller, and Power Kubb's moves. */
@OptIn(ExperimentalComposeUiApi::class)
class PowerPadTest {
    private fun board(mode:KubbMode,play:(Game,()->Unit,(Control)->Unit)->Unit) {
        val dir=Files.createTempDirectory("power-pad").toFile()
        try {
            com.throwingwood.pitch.Checkpoints(dir,"hand-taught").save(obj("handTaught" to true))
            Game(dir).use {g->
                val scene=ImageComposeScene(1280,800,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render()=repeat(5) {time+=100_000_000;scene.render(time).close()}
                try {
                    g.practice();render()
                    if(mode==KubbMode.POWER) {
                        g.session.open(Session.Mode.BACKYARD,modeOptions(g.engine,mode,"Player","easy","beginner",6),"easy")
                        repeat(400) {if(!g.session.ready || g.session.isCpu) {g.session.tick(.2);render()}}
                        assertTrue(g.session.ready && !g.session.isCpu)
                    }
                    render()
                    play(g,::render) {g.press(Press(it,Source.XBOX,time*1e-9));render()}
                } finally {scene.close()}
            }
        } finally {dir.deleteRecursively()}
    }

    @Test fun xOpensAndClosesTheMovesAndBCloses()=board(KubbMode.POWER) {g,_,press->
        val meter=assertNotNull(g.meter)
        assertFalse(meter.open)
        press(Control.WEST);assertTrue(meter.open)
        press(Control.WEST);assertFalse(meter.open)
        press(Control.WEST);press(Control.EAST);assertFalse(meter.open)
        assertEquals(Page.BOARD,g.page,"B left the moves, not the pitch")
    }
    @Test fun theMovesStayShutWhileTheHandIsUp()=board(KubbMode.POWER) {g,_,press->
        press(Control.SOUTH)
        assertEquals(TimedThrow.Phase.POWER,g.session.stroke.phase)
        press(Control.WEST)
        assertFalse(assertNotNull(g.meter).open)
        assertEquals(TimedThrow.Phase.POWER,g.session.stroke.phase)
    }
    @Test fun xIsNothingInAnotherGame()=board(KubbMode.KUBB) {g,_,press->
        press(Control.WEST)
        assertEquals(Page.BOARD,g.page)
        assertEquals(TimedThrow.Phase.THROW,g.session.stroke.phase)
        assertNotEquals(true,g.meter?.open)
    }
    /** A place is asked for: a controller has a kubb, or the middle of the ground, to move from at once. */
    @Test fun aPlaceIsPickedFromTheStart()=board(KubbMode.POWER) {g,render,press->
        val meter=assertNotNull(g.meter)
        press(Control.WEST)
        val kubbs=g.session.picture.items("items").filter {it.str("kind")=="kubb"}.take(2).map {obj("kubb" to it.str("id"))}
        meter.buy(obj("id" to "shield","ok" to true,"aim" to "kubb","targets" to org.json.JSONArray(kubbs)));render()
        val first=assertNotNull(g.session.fx.targets).kubb
        assertEquals(kubbs[0].str("kubb"),first)
        meter.nudge(Direction.RIGHT)
        assertEquals(kubbs[1].str("kubb"),assertNotNull(g.session.fx.targets).kubb)
        press(Control.EAST);assertNull(meter.aiming);assertTrue(meter.open,"B goes back to the moves")
        meter.buy(obj("id" to "boulder","ok" to true,"aim" to "point","targets" to obj("x0" to -2,"y0" to 1,"x1" to 2,"y1" to 3,"r" to .35)));render()
        assertNotNull(assertNotNull(g.session.fx.targets).at)
    }
}
