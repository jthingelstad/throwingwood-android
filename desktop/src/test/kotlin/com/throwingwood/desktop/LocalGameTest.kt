package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.Checkpoints
import com.throwingwood.renderer.*
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

@OptIn(ExperimentalComposeUiApi::class)
class LocalGameTest {
    private fun local(root:File):Game {
        PublicModes(root).update(obj("engine" to "4.1","beta" to org.json.JSONArray(listOf("power")),
            "disabled" to org.json.JSONArray(),"public" to org.json.JSONArray(listOf("baseball"))))
        return Game(root,carried=EngineCatalog())
    }

    /** A build with no site opens the form too, from Settings and over a game: only sending needs one. */
    @Test fun feedbackOpensWithNoSite()=SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("feedback").toFile()
        try {
            local(dir).use { g ->
                assertFalse(g.hasApi)
                for(over in listOf(false,true)) {
                    if(over)g.play()
                    g.push(Page.FEEDBACK)
                    val scene=ImageComposeScene(1060,680,Density(1f)){ DesktopUI(g) }
                    try {repeat(3){scene.render(System.nanoTime()).close()}} finally {scene.close()}
                    assertEquals(Page.FEEDBACK,g.page)
                    g.back()
                }
            }
        } finally {dir.deleteRecursively()}
    }

    @Test fun separateSaves()=SwingUtilities.invokeAndWait {
        for(minor in listOf("3.2","3.3")) {
            val dir=Files.createTempDirectory("kept").toFile()
            try {
                val legacy=Checkpoints(dir)
                EngineCatalog().use { release ->
                    assertEquals("4.1",release.newest)
                    val old=Session(release.engine(minor))
                    old.save=legacy::save
                    old.open(Session.Mode.BACKYARD,Backyard().options("Player",12))
                }
                val before=legacy.read().str("hash")
                local(dir).use { g ->
                    val s=g.session
                    g.play()
                    assertEquals(minor,s.engine.minor,g.error)
                    assertFalse(s.usesHand)
                    // the hand is drawn on the old engine's own marks, and says what went wrong as it does on 4.x
                    repeat(400) {if(!s.ready)s.tick(.05)}
                    assertTrue(s.ready)
                    s.tap(100.0)
                    val dial=s.state.child("dial")
                    val drawn=checkNotNull(s.stroke.timing)
                    assertEquals(dial.num("powerLo"),drawn.powerLo,0.0)
                    assertEquals(dial.num("releaseHi"),drawn.releaseHi,0.0)
                    s.tap(100.01)
                    assertEquals("start",s.stroke.miss)
                    assertNull(s.stroke.timing)
                    s.stroke.cancel()
                    assertEquals(before,s.track.str("hash"))
                    g.home()
                    Checkpoints(dir,"hand-taught").save(obj("handTaught" to true))
                    g.play(false)
                    assertEquals("4.1",s.engine.minor)
                    assertTrue(s.usesHand)
                    val four=s.track.str("hash")
                    g.startBaseball()
                    assertTrue(s.usesHand)
                    val baseball=s.track.str("hash")
                    Checkpoints(dir,"hand-taught").clear()
                    g.play()
                    assertFalse(s.lesson)
                    assertEquals(four,s.track.str("hash"))
                    g.startBaseball(true)
                    assertEquals(baseball,s.track.str("hash"))
                    assertFalse(s.lesson)
                    assertFalse(Checkpoints(dir,"hand-taught").exists)
                    assertEquals(before,legacy.read().str("hash"))
                }
                Game(dir,carried=EngineCatalog().alone(minor)).use { g ->
                    g.play()
                    assertEquals(minor,g.session.engine.minor)
                    assertEquals(before,g.session.track.str("hash"))
                }
            } finally {dir.deleteRecursively()}
        }
    }

    @Test fun everyLengthAndRank() {
        EngineCatalog().use { engines ->
            val s=Session(engines.engine())
            for(innings in 6..9)for(rank in ranks) {
                val setup=baseballOptions("{1}","hard",rank,innings)
                s.open(Session.Mode.BACKYARD,setup,"hard")
                assertEquals(innings,s.need.child("variant").getInt("innings"))
                assertEquals(rank,s.need.child("throwers").child("B").str("level"))
                assertEquals("{1}",s.need.child("throwers").child("A").str("name"))
                assertEquals("ballpark",s.scene)
            }
            assertFailsWith<IllegalArgumentException>{baseballOptions("Play","hard","pro",5)}
        }
    }

    @Test fun firstRunSwingChooseBotCloseAndResume()=SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("baseball").toFile()
        val reference=JSONObject(javaClass.getResource("/baseball-hand.json")!!.readText())
        try {
            local(dir).use { g ->
                assertEquals(listOf("4.1","3.3","3.2"),g.engines.carries)
                assertEquals("easy",g.backyard.level)
                val s=g.session
                val scene=ImageComposeScene(1060,680,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun picture(name:String) {
                    repeat(5) { i ->
                        time+=100_000_000
                        scene.render(time).use { image ->
                            if(i==4) File("build/review/baseball","$name.png").apply {
                                parentFile.mkdirs()
                                writeBytes(image.encodeToData()!!.bytes)
                            }
                        }
                    }
                }
                fun settle() {
                    repeat(600) { if(!s.busy)return; s.tick(.05) }
                    fail("throw did not settle")
                }
                try {
                    picture("home")
                    g.push(Page.BASEBALL)
                    picture("setup")
                    g.startBaseball()
                    assertEquals(Page.BOARD,g.page,g.error)
                    assertTrue(s.guided && s.lesson && s.usesHand)
                    assertEquals(4.25,s.state.child("aim").child("marker").getDouble("y"))
                    assertFalse(Checkpoints(dir,"baseball-4").exists)
                    s.aim("setTarget",obj("x" to 1,"y" to 8,"snap" to true))
                    assertEquals(4.25,s.state.child("aim").child("marker").getDouble("y"))
                    picture("guided")
                    val start=System.nanoTime()*1e-9-3.0
                    g.pressed(start)
                    picture("white")
                    g.pressed(start+2.5)
                    picture("gold")
                    g.pressed(start+3.7)
                    settle()
                    assertEquals(true,s.lessonResult)
                    picture("repeat")
                    assertTrue(s.lesson && !s.guided)
                    assertFalse(s.state.items("items").first().optBoolean("toppled"))
                    g.pressed(12.0);g.pressed(13.924);g.pressed(14.524)
                    settle()
                    assertEquals(true,s.lessonResult)
                    picture("opening")
                    assertFalse(s.lesson)
                    assertEquals("togo",s.kind)
                    assertEquals("baseball",s.need.child("variant").str("id"))
                    assertEquals(6,s.need.child("variant").optInt("innings"))
                    assertTrue(Checkpoints(dir,"baseball-4").exists)
                    // The identical server-independent opening gives the local player the choice.
                    s.open(Session.Mode.BACKYARD,reference.child("setup"),"easy")
                    g.correction=.020
                    g.pressed(20.0);g.pressed(21.505);g.pressed(22.089)
                    settle()
                    assertEquals("variant",s.kind)
                    picture("order")
                    s.act(obj("type" to "variant","act" to "choose","bat" to "last"))
                    assertTrue(s.isCpu)
                    s.speed=8
                    repeat(300) { if(s.track.items("log").size<3)s.tick(1.0/60) }
                    assertEquals(3,s.track.items("log").size)
                    assertTrue(s.track.items("log").last().child("a").has("swing"))
                } finally {scene.close()}
            }
            val save=Checkpoints(dir,"baseball-4").read()
            assertEquals(3,save.items("log").size)
            assertFalse(Checkpoints(dir).exists)
            local(dir).use { g ->
                g.startBaseball(true)
                val s=g.session
                assertFalse(s.lesson)
                assertEquals(save.str("hash"),s.track.str("hash"),g.error)
                assertTrue(s.isCpu)
                s.speed=8
                // each result carries what the throw meant in Baseball
                var said=0
                repeat(3000) {
                    if(s.isCpu || s.busy)s.tick(.05)
                    val v=s.verdict ?: return@repeat
                    assertEquals("baseball",v.mode?.str("id"))
                    if(v.mode!!.items("events").isEmpty() || said++>0)return@repeat
                    val scene=ImageComposeScene(1060,680,Density(1f)){ DesktopUI(g) }
                    try {
                        var time=System.nanoTime()
                        repeat(8){scene.render(time.also {time+=100_000_000}).close()}
                        scene.render(time).use { File("build/review/baseball/result.png").writeBytes(it.encodeToData()!!.bytes) }
                    } finally {scene.close()}
                }
                assertTrue(said>0)
                assertTrue(s.ready)
                assertEquals("A",s.need.str("side"))
                g.language.choose("sv",g::persist)
                val scene=ImageComposeScene(1060,680,Density(1f)){ DesktopUI(g) }
                try {
                    var time=System.nanoTime()
                    repeat(4){scene.render(time.also {time+=100_000_000}).close()}
                    scene.render(time).use { File("build/review/baseball/swedish-resumed.png").writeBytes(it.encodeToData()!!.bytes) }
                    val hash=g.engine.call("hash").str("hash")
                    val track=s.track.toString()
                    g.language.choose("es",g::persist)
                    repeat(4){scene.render(time.also {time+=100_000_000}).close()}
                    scene.render(time).use { File("build/review/baseball/spanish-resumed.png").writeBytes(it.encodeToData()!!.bytes) }
                    assertEquals(hash,g.engine.call("hash").str("hash"))
                    assertEquals(track,s.track.toString())
                } finally {scene.close()}
                s.act(obj("type" to "resign","side" to "A"))
                assertEquals(Page.END,g.page)
                assertFalse(Checkpoints(dir,"baseball-4").exists)
                g.play(false)
                assertTrue(s.usesHand && !s.lesson)
                assertTrue(Checkpoints(dir,"backyard-4").exists)
                g.practice()
                assertTrue(s.usesHand && !s.lesson)
            }
        } finally {dir.deleteRecursively()}
    }
}
