package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class ModesTest {
    private fun config()=obj("engine" to "4.1","public" to JSONArray(listOf("baseball","speed","power")),
        "disabled" to JSONArray(),"beta" to JSONArray(listOf("power")))
    private fun temp(test:(File)->Unit) {
        val root=Files.createTempDirectory("modes").toFile()
        try { test(root) } finally {root.deleteRecursively()}
    }
    @Test fun publicOnly()=temp {root->
        val gates=PublicModes(root)
        assertFalse(gates.allows(KubbMode.BASEBALL))
        assertTrue(gates.allows(KubbMode.SPEED,true))
        assertFalse(PublicModes(root).allows(KubbMode.MANY))
        assertFalse(gates.update(config().put("engine","4.2")))
        assertFalse(gates.update(config().put("public",JSONArray().put(0))))
        assertTrue(gates.update(config().put("disabled",JSONArray(listOf("power")))))
        assertTrue(PublicModes(root).allows(KubbMode.MANY))
        assertFalse(PublicModes(root).allows(KubbMode.POWER,true))
    }
    @Test fun exclusiveAnonymousCounts() {
        val expected=listOf(Counts.Event.HIT_1,Counts.Event.HIT_3,Counts.Event.HIT_6,Counts.Event.HIT_12)
        for(n in 1..13)temp {root->
            val counts=mutableListOf<Counts.Event>()
            fun new()=HandProgress(root){counts+=it}
            new().recognize(false)
            new().recognize(true)
            assertFalse(new().returning)
            repeat(2) {new().started();new().decision(it>0)}
            repeat(n-1) {new().released(false)}
            repeat(2) {new().released(true);new().finish(true)}
            assertTrue(new().returning)
            val bin=listOf(1,3,6,12).indexOfFirst {it>=n}
            assertEquals(listOfNotNull(Counts.Event.HAND_STARTED,Counts.Event.LESSON_DONE,
                expected.getOrNull(bin),Counts.Event.HAND_GAME_FINISHED),counts)
        }
    }
    private fun release(s:Session,t:Double) {
        assertTrue(s.ready,"${s.kind} ${s.variant.str("phase")} ${s.raceTime}")
        val timing=s.state.child("dial").getJSONObject("timing")
        val power=t+timing.num("back")/timing.num("descent")
        s.tap(t);s.tap(power);s.tap(power+(timing.num("back")+timing.num("stop"))/timing.num("sweep"))
    }
    private fun picture(g:Game,name:String) {
        val scene=ImageComposeScene(1060,680,Density(1f)){ DesktopUI(g) }
        try {
            var time=System.nanoTime()
            repeat(4){scene.render(time.also {time+=100_000_000}).close()}
            scene.render(time).use { File("build/review/modes","$name.png").apply {
                parentFile.mkdirs()
                writeBytes(it.encodeToData()!!.bytes)
            }}
        } finally {scene.close()}
    }
    @Test fun raceResumeThroughFinal()=SwingUtilities.invokeAndWait {
        for(mode in listOf(KubbMode.SPEED,KubbMode.MANY))temp {root->
            val engines=developmentCatalog("test",::engineResources)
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
                picture(g,"${mode.name}-final")
                val t=s.track
                val hash=t.str("hash")
                g.engine.call("restore",obj("snap" to t.str("start"),"strict" to true))
                t.items("log").forEach {step->
                    val response=g.engine.call("apply",step.getJSONObject("a"))
                    assertTrue(response.optBoolean("ok"),response.str("why"))
                    assertEquals(step.str("h"),g.engine.call("hash").str("hash"))
                }
                assertEquals(hash,g.engine.call("hash").str("hash"))
            }
        }
    }
    @Test fun earnedMoveAndReplay()=SwingUtilities.invokeAndWait {
        temp {root->
            Game(root,carried=developmentCatalog("test",::engineResources)).use {g->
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
                g.back()
                s.act(obj("type" to "variant","act" to "buy","move" to move.str("id"),"frame" to s.variant.str("frame")))
                assertTrue(s.variant.optBoolean("bought"),s.notice)
                picture(g,"power-move")
                s.act(obj("type" to "resign","side" to "A"))
                assertEquals(Page.END,g.page)
                val t=s.track
                s.open(Session.Mode.REPLAY,t)
                repeat(600) {if(!s.replayDone || s.busy)s.tick(.05)}
                assertTrue(s.replayDone)
                assertEquals(t.str("hash"),s.engine.call("hash").str("hash"))
            }
        }
    }
}
