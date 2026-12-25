package com.throwingwood.desktop

import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import java.awt.Canvas
import java.awt.event.MouseEvent
import java.nio.file.Files
import kotlin.math.hypot
import kotlin.test.*

/** The mouse on the pitch: it aims, and only THROW starts a throw. */
@OptIn(ExperimentalComposeUiApi::class)
class PitchMouseTest {
    private class Table(density:Float=1f):AutoCloseable {
        private val dir=Files.createTempDirectory("pitch-mouse").toFile().also {
            com.throwingwood.pitch.Checkpoints(it,"hand-taught").save(obj("handTaught" to true))
        }
        val g=Game(dir)
        val s=g.session
        private val scene=ImageComposeScene((1280*density).toInt(),(800*density).toInt(),Density(density)) { DesktopUI(g) }
        private var time=System.nanoTime()
        fun render(times:Int=5) = repeat(times) {time+=100_000_000;scene.render(time).close()}
        init {g.practice();render()}
        val mark get()=s.state.child("aim").child("marker")
        val seat get()=s.state.child("aim").child("thrower")
        fun on(x:Double,y:Double,z:Double=0.0)=checkNotNull(g.drawing.point(x,y,z)).let {(a,b)->Offset(a,b)}
        fun send(type:PointerEventType,at:Offset,held:Boolean=false) = scene.sendPointerEvent(type,at,timeMillis=time/1_000_000,type=PointerType.Mouse,
            buttons=PointerButtons(isPrimaryPressed=held),button=PointerButton.Primary.takeIf {type!=PointerEventType.Move},
            nativeEvent=if(type!=PointerEventType.Press)null else MouseEvent(Canvas(),MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),
                MouseEvent.BUTTON1_DOWN_MASK,at.x.toInt(),at.y.toInt(),1,false,MouseEvent.BUTTON1))
        fun click(at:Offset) {send(PointerEventType.Press,at,true);send(PointerEventType.Release,at);render()}
        fun drag(from:Offset,by:Offset) {
            send(PointerEventType.Press,from,true)
            for(i in 1..10) {time+=16_000_000;send(PointerEventType.Move,from+by*(i/10f),true);render(1)}
            send(PointerEventType.Release,from+by);render()
        }
        override fun close() {scene.close();g.close()}
    }

    @Test fun aClickOnThePitchAimsAndNeverThrows() = listOf(1f,2f).forEach {density->
        Table(density).use {t->
            val kubbs=t.s.state.items("items").filter {it.str("kind")=="kubb" && it.num("y")>7}.sortedBy {it.num("x")}
            assertTrue(kubbs.size>1)
            for(k in kubbs) {
                // its upper half: the ground there is far behind it
                t.click(t.on(k.num("x"),k.num("y"),.12))
                assertTrue(hypot(t.mark.num("x")-k.num("x"),t.mark.num("y")-k.num("y"))<.15,"${k.str("id")} at $density: ${t.mark}")
                assertEquals(TimedThrow.Phase.THROW,t.s.stroke.phase)
            }
            t.click(Offset(400f*density,20f*density)) // the sky
            assertEquals(TimedThrow.Phase.THROW,t.s.stroke.phase)
        }
    }
    @Test fun theTargetAndTheThrowerAreDragged() = Table().use {t->
        val x=t.mark.num("x")
        t.drag(t.on(x,t.mark.num("y")),Offset(80f,0f))
        assertTrue(t.mark.num("x")>x+.1,"the target went from $x to ${t.mark.num("x")}")
        assertEquals(TimedThrow.Phase.THROW,t.s.stroke.phase)
        val still=t.mark.num("x")
        t.drag(Offset(300f,520f),Offset(120f,0f)) // the empty pitch: a mouse's drag there is nothing
        assertEquals(still,t.mark.num("x"))
    }
    @Test fun onceItSwingsAClickAnywhereIsTheNextStep() = Table().use {t->
        val before=t.mark.toString()
        t.click(Offset(1160f,700f)) // THROW
        assertEquals(TimedThrow.Phase.POWER,t.s.stroke.phase)
        t.send(PointerEventType.Press,Offset(400f,300f),true);t.send(PointerEventType.Release,Offset(400f,300f))
        assertNotEquals(TimedThrow.Phase.POWER,t.s.stroke.phase)
        assertEquals(before,t.mark.toString())
    }
}
