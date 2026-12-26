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
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

/** Home's modes as the web has them: the carousel, the picker, the card and what PLAY opens. */
@OptIn(ExperimentalComposeUiApi::class)
class HomeModesTest {
    private fun temp(returning:Boolean=true,test:(File)->Unit)=SwingUtilities.invokeAndWait {
        val root=Files.createTempDirectory("home").toFile()
        Checkpoints(root,"hand-taught").save(obj("handTaught" to true))
        Checkpoints(root,"hand-progress").save(obj("returning" to returning))
        try { test(root) } finally {root.deleteRecursively()}
    }
    /** Home drawn at [w] by [h] points, pressed and photographed. */
    private class Screen(val g:Game,val w:Int,val h:Int,val scale:Float=1f,font:Float=1f):AutoCloseable {
        val scene=ImageComposeScene((w*scale).toInt(),(h*scale).toInt(),Density(scale,font)) {DesktopUI(g)}
        var time=System.nanoTime()
        fun render(name:String?=null,frames:Int=8)=repeat(frames) {i->
            time+=100_000_000
            scene.render(time).use {
                if(name!=null && i==frames-1)File("build/review/home/$name.png").apply {parentFile.mkdirs()}
                    .writeBytes(it.encodeToData()!!.bytes)
            }
        }
        private fun send(type:PointerEventType,x:Float,y:Float)=scene.sendPointerEvent(type,Offset(x*scale,y*scale),
            timeMillis=time/1_000_000,type=PointerType.Mouse,buttons=PointerButtons(type!=PointerEventType.Release),
            button=if(type==PointerEventType.Move)null else PointerButton.Primary)
        fun tap(x:Float,y:Float) {send(PointerEventType.Press,x,y);render(frames=1);send(PointerEventType.Release,x,y);render()}
        fun swipe(x:Float,y:Float,dx:Float,dy:Float=0f) {
            send(PointerEventType.Press,x,y)
            for(i in 1..8) {render(frames=1);send(PointerEventType.Move,x+dx*i/8,y+dy*i/8)}
            send(PointerEventType.Release,x+dx,y+dy)
            render()
        }
        fun key(control:Control,direction:Direction=Direction.FORWARD,source:Source=Source.XBOX) {
            g.press(Press(control,source,time/1e9,direction));render()
        }
        override fun close()=scene.close()
    }
    private val Game.at get()=homeMode

    @Test fun aSwipeAnArrowAndAControllerChangeTheMode()=temp {root->
        Game(root).use {g->Screen(g,390,844).use {s->
            s.render()
            assertEquals(HomeMode.KUBB,g.at)
            s.swipe(280f,260f,-150f)
            assertEquals(HomeMode.BASEBALL,g.at,"left is the next")
            assertEquals(Page.PLAY,g.page,"a swipe is not a press")
            s.swipe(110f,260f,150f)
            assertEquals(HomeMode.KUBB,g.at)
            s.swipe(200f,260f,-20f)
            assertEquals(HomeMode.KUBB,g.at,"too short")
            if(g.page!=Page.PLAY)g.back() // it was a press then
            s.render()
            s.swipe(110f,260f,150f)
            assertEquals(HomeMode.SPEED,g.at,"round the end")
            // the arrows either side of the picture
            val y=arrowRow(s)
            s.tap(364f,y);assertEquals(HomeMode.KUBB,g.at)
            s.tap(26f,y);assertEquals(HomeMode.SPEED,g.at)
            // a controller and a keyboard, once the picture has the focus
            for((control,source) in listOf(Control.DPAD to Source.XBOX,Control.ARROWS to Source.KEYBOARD)) {
                g.controls.clear?.invoke();s.render()
                var steps=0
                while(g.controls.sideways==null && steps++<12)s.key(Control.TAB,source=Source.KEYBOARD)
                assertNotNull(g.controls.sideways,"the picture takes the focus")
                val from=g.at
                s.key(control,Direction.RIGHT,source)
                assertEquals((from.ordinal+1)%4,g.at.ordinal)
                s.key(control,Direction.LEFT,source)
                assertEquals(from,g.at)
                assertNotNull(g.controls.sideways,"and keeps it")
            }
        }}
        // the mode left on is there the next time
        Game(root).use {assertEquals(HomeMode.SPEED,it.at)}
    }
    private fun finishKubb(g:Game) {
        g.backyard=g.backyard.copy(togo=false)
        g.play(false)
        assertEquals(Page.BOARD,g.page,g.error)
        g.session.act(obj("type" to "resign","side" to "A"))
        val until=System.currentTimeMillis()+20000
        while(g.page!=Page.END && System.currentTimeMillis()<until) {g.session.tick(5.0);Thread.sleep(2)}
        g.home()
    }
    /** The height of the arrows: the middle of the carousel, wherever this window puts it. */
    private fun arrowRow(s:Screen):Float {
        val from=s.g.at
        for(y in 150..420 step 15) {
            s.tap(364f,y.toFloat())
            if(s.g.at!=from) {s.tap(26f,y+30f);assertEquals(from,s.g.at);return y+30f}
        }
        fail("no arrow")
    }
    @Test fun aPressOnThePictureOpensThePickerAndTheCardStartsTheGame()=temp {root->
        Game(root).use {g->Screen(g,390,844).use {s->
            s.render()
            s.tap(195f,260f)
            assertEquals(Page.MODES,g.page)
            s.render("phone-picker")
            s.tap(290f,330f) // Baseball, at the right of Kubb
            assertEquals(Page.PLAY,g.page)
            assertEquals(HomeMode.BASEBALL,g.at)
            g.pickLevel(KubbMode.BASEBALL,"club")
            g.push(Page.LEVELS);s.render("phone-level");g.back()
            g.playHome(HomeMode.BASEBALL)
            assertEquals(Page.BASEBALL,g.page);s.render("phone-before-baseball")
            // the card's own button, wherever it is, starts it at the level picked
            for(y in 100..500 step 20)if(g.page==Page.BASEBALL)s.tap(195f,y.toFloat())
            assertEquals(Page.BOARD,g.page,g.error)
            assertEquals("club",g.session.track.str("computer").ifBlank {g.session.computer})
            // left and come back to: the web's three ways on
            g.home();s.render()
            g.playHome(HomeMode.BASEBALL)
            s.render("phone-before-kept")
            g.back()
            assertEquals(HomeMode.BASEBALL,g.at,"Home stays in the mode")
            s.render("phone-baseball-kept")
        }}
        Game(root).use {assertEquals("club",it.levelIn(KubbMode.BASEBALL))}
    }
    @Test fun aLockedModeIsOnlyLookedAt()=temp(false) {root->
        Game(root).use {g->Screen(g,390,844).use {s->
            s.render("phone-locked-kubb")
            s.swipe(280f,260f,-150f)
            assertEquals(HomeMode.BASEBALL,g.at)
            s.render("phone-locked")
            // nothing under the picture starts it
            for(y in 640..820 step 20) {s.tap(195f,y.toFloat());assertEquals(Page.PLAY,g.page)}
            assertNull(g.modeWithGames)
            g.push(Page.MODES);s.render("phone-picker-locked")
            s.tap(290f,330f)
            assertEquals(Page.MODES,g.page,"a locked one does nothing")
        }}
        Game(root).use {g->
            assertEquals(HomeMode.KUBB,g.at,"not kept")
            // it opens while it is looked at: that is the picked one now
            Screen(g,390,844).use {s->
                g.pick(HomeMode.POWER)
                s.render()
                finishKubb(g)
                assertEquals(HomeMode.POWER,g.at)
                s.render()
            }
        }
        Game(root).use {assertEquals(HomeMode.POWER,it.at)}
    }
    /** Every page at every shape, for a person to compare with the web's. */
    @Test fun theHomeAtEverySize()=temp {root->
        Game(root).use {g->
            for((shape,at) in listOf("phone" to (390 to 844),"side" to (844 to 390),"small" to (880 to 600),"window" to (1060 to 680),"wide" to (1440 to 900)))
                Screen(g,at.first,at.second,if(shape=="wide")1f else 1.5f).use {s->
                    for(mode in HomeMode.entries) {
                        g.home();g.pick(mode);s.render("$shape-${mode.id}")
                        if(mode!=HomeMode.KUBB) {
                            g.push(Page.HOW);s.render("$shape-how-${mode.id}");g.back()
                            g.playHome(mode);s.render("$shape-before-${mode.id}");g.back()
                        }
                    }
                    g.push(Page.MODES);s.render("$shape-picker");g.back()
                    g.push(Page.LEVELS);s.render("$shape-level");g.back()
                }
            // the longest words at the largest text, from top to end
            for(language in listOf("de","fr")) {
                g.language.restoreGuest(language)
                g.home();g.pick(HomeMode.POWER)
                Screen(g,390,844,1.5f,2f).use {s->
                    s.render("large-$language")
                    g.push(Page.MODES);s.render("large-$language-picker");g.back()
                    g.push(Page.LEVELS);s.render("large-$language-level");g.back()
                    g.push(Page.HOW);s.render("large-$language-how");g.back()
                }
            }
        }
    }
}
