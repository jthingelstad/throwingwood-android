package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.nio.file.Files
import kotlin.test.*

class PlayTest {
    @Test fun playThroughToResultAndClearCheckpoint() {
        val dir=Files.createTempDirectory("full-match").toFile()
        try {
            Game(dir).use { g ->
                val s=g.session
                g.page=Page.BOARD
                s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",12))
                assertTrue(g.saveExists)
                fun tap(time:Double)=g.press(Press(Control.SOUTH,Source.XBOX,time))
                for(i in 0..200) {
                    if(g.page==Page.END) break
                    when {
                        s.busy || s.isCpu -> {
                            tap(20.0)
                            repeat(1000) { if(s.busy)s.tick(.08) }
                        }
                        s.kind=="raise" -> s.act(obj("type" to "raise"))
                        s.kind=="punish" -> s.act(obj("type" to "punish",
                            "x" to s.cursor!!.num("x"),"y" to s.cursor!!.num("y")))
                        s.ready -> {
                            val dial=s.state.child("dial")
                            val power=(dial.num("powerHi")+dial.num("powerLo"))/2
                            val stop=(dial.num("releaseHi")+dial.num("releaseLo"))/2
                            tap(10.0)
                            tap(10+power/90)
                            tap(10+power/90+(power+stop)/400)
                        }
                        else -> fail(s.kind)
                    }
                    assertTrue(g.error.isEmpty(),g.error)
                }
                assertEquals(Page.END,g.page)
                assertTrue(s.track.str("winner") in listOf("A","B"))
                assertFalse(g.saveExists)
                assertEquals(s.track.str("hash"),g.engine.call("hash").str("hash"))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun threeTapsOnEverySceneAndBotTurn() {
        val dir=Files.createTempDirectory("backyard").toFile()
        com.throwingwood.pitch.Checkpoints(dir,"hand-taught").save(obj("handTaught" to true))
        try {
            Game(dir).use { g ->
                val s=g.session
                fun tap(key:Control,time:Double=1.0,dir:Direction=Direction.FORWARD) =
                    g.press(Press(key,Source.KEYBOARD,time,dir))
                fun swing(button:Control) {
                    assertTrue(s.ready,s.kind)
                    val dial=s.state.child("dial")
                    val timing=dial.getJSONObject("timing")
                    val power=timing.num("back")
                    val stop=timing.num("stop")
                    val set=10+power/timing.num("descent")+g.correction
                    tap(button,10.0)
                    tap(button,set)
                    assertEquals(power,s.stroke.hand.back,1e-6)
                    tap(button,set+(power+stop)/timing.num("sweep"))
                    assertTrue(s.busy)
                    repeat(500) { if(s.busy)s.tick(.08) }
                    assertFalse(s.busy)
                    assertTrue(g.error.isEmpty(),g.error)
                }
                g.correction=.085
                for(scene in g.scenes) {
                    g.practice(scene.str("id"))
                    assertTrue(s.view.on,"a computer shows the whole pitch")
                    tap(Control.V)
                    assertFalse(s.view.on)
                    tap(Control.V)
                    assertTrue(s.view.on)
                    tap(Control.ARROWS,dir=Direction.LEFT)
                    tap(Control.WASD,dir=Direction.RIGHT)
                    tap(Control.R)
                    tap(Control.Q)
                    swing(Control.CLICK)
                    s.aim("setDrill",obj("on" to true))
                    swing(Control.TRIGGER)
                }
                g.backyard=Backyard(togo=false)
                g.play(false)
                val before=s.state.child("aim").child("marker").num("x")
                tap(Control.RB)
                assertNotEquals(before,s.state.child("aim").child("marker").num("x"))
                swing(Control.SPACE)
                val hash=s.track.str("hash")
                g.home()
                g.play()
                assertEquals(hash,g.engine.call("hash").str("hash"))
                swing(Control.ENTER)
                assertTrue(s.isCpu)
                tap(Control.SOUTH)
                repeat(1000){ if (s.busy)s.tick(.02) }
                assertFalse(s.isCpu)
                assertTrue(s.track.items("log").size>2)
                assertTrue(g.error.isEmpty(),g.error)
            }
        } finally { dir.deleteRecursively() }
    }
}
