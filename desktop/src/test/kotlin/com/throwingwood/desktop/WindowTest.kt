package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.io.File
import java.awt.Canvas
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

private class VirtualPad(private val pads:Gamepads,private val game:Game):AutoCloseable {
    private external fun attach():Int
    private external fun set(id:Int,button:Int,down:Boolean):Boolean
    private external fun detach(id:Int)
    init { System.loadLibrary("virtualpad") }
    private val id=attach()
    init {
        check(id!=0)
        pads.poll { }
        check(set(id,-1,false))
        pads.poll { }
    }
    fun press(button:Int) {
        check(set(id,button,true))
        pads.poll(game::press)
        check(set(id,button,false))
        pads.poll(game::press)
    }
    override fun close() = detach(id)
}

@OptIn(ExperimentalComposeUiApi::class)
class WindowTest {
    @Test fun deck() = review(1280,800)
    @Test fun wide() = review(1280,720)

    private fun review(width:Int,height:Int) = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("backyard-test").toFile()
        val out=File("build/review/${width}x$height").apply { mkdirs() }
        try {
            Game(dir).use { g ->
                val scene=ImageComposeScene(width,height,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun render(file:String?=null) {
                    repeat(5) { i ->
                        time+=100_000_000
                        scene.render(time).use {
                            if(i==4 && file!=null) File(out,"$file.png").writeBytes(it.encodeToData()!!.bytes)
                        }
                    }
                }
                try {
                    render("home")
                    g.practice()
                    render()
                    val s=g.session
                    val component=Canvas()
                    val whenMs=System.currentTimeMillis()
                    val click=MouseEvent(component,MouseEvent.MOUSE_PRESSED,whenMs-800,
                        MouseEvent.BUTTON1_DOWN_MASK,550,300,1,false,MouseEvent.BUTTON1)
                    scene.sendPointerEvent(PointerEventType.Press,Offset(550f,300f),
                        type=PointerType.Mouse,button=PointerButton.Primary,nativeEvent=click)
                    scene.sendPointerEvent(PointerEventType.Release,Offset(550f,300f),
                        type=PointerType.Mouse,button=PointerButton.Primary)
                    render("throw")
                    assertEquals(TimedThrow.Phase.POWER,s.stroke.phase)
                    val keyboard=Keyboard()
                    fun key(code:Int,modifiers:Int=0) {
                        for(id in listOf(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED)) {
                            val e=KeyEvent(component,id,System.currentTimeMillis(),modifiers,code,KeyEvent.CHAR_UNDEFINED)
                            assertTrue(keyboard.dispatch(e,g::press){g.fullscreen=!g.fullscreen})
                        }
                    }
                    key(KeyEvent.VK_F11)
                    assertTrue(g.fullscreen)
                    key(KeyEvent.VK_ENTER,KeyEvent.ALT_DOWN_MASK)
                    assertFalse(g.fullscreen)
                    key(KeyEvent.VK_ESCAPE)
                    render()
                    assertEquals(Page.MENU,g.page)
                    Gamepads().use { pads ->
                        VirtualPad(pads,g).use { pad ->
                            pad.press(12) // D-pad down
                            render("focus")
                            assertEquals(Source.XBOX,g.controls.source)
                            assertNotNull(g.controls.select)
                            pad.press(1) // east
                            render()
                            assertEquals(Page.BOARD,g.page)
                            pad.press(-1) // right trigger
                            assertEquals(TimedThrow.Phase.POWER,s.stroke.phase)
                            pad.press(6) // Start
                            assertEquals(Page.MENU,g.page)
                            render()
                            pad.press(0) // south
                            render()
                            assertEquals(Page.BOARD,g.page)
                            g.home()
                            render()
                            assertNotNull(g.controls.select)
                            pad.press(0) // Change
                            render()
                            assertEquals(Page.SETUP,g.page)
                            pad.press(12)
                            render()
                            assertNotNull(g.controls.select)
                            pad.press(1)
                            render()
                            assertEquals(Page.PLAY,g.page)
                            pad.press(14) // right to Practice
                            render()
                            pad.press(0)
                            render()
                            assertEquals(Page.BOARD,g.page)
                            assertEquals(Session.Mode.PRACTICE,s.mode)
                        }
                    }
                    g.home()
                    g.play(false)
                    render("backyard")
                    assertTrue(g.saveExists)
                } finally { scene.close() }
            }
            Game(dir).use { g ->
                g.play()
                assertEquals(Page.BOARD,g.page,g.error)
                assertEquals(Session.Mode.BACKYARD,g.session.mode)
            }
        } finally { dir.deleteRecursively() }
    }
}
