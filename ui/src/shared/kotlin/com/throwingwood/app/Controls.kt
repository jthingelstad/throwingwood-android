package com.throwingwood.app

import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import kotlin.math.hypot

class Controls(initial:Source) {
    var source by mutableStateOf(initial)
    var row by mutableIntStateOf(0)
    var wide by mutableStateOf(false)
        private set
    var changePage: ((Boolean) -> Boolean)? = null
    var select: (() -> Unit)? = null
    var focus: ((FocusDirection) -> Boolean)? = null
    var clear: (() -> Unit)? = null
    var scrollPage: ((Boolean) -> Boolean)? = null
    fun reset() { wide=false; row=0; clear?.invoke() }

    fun context(g:Game):Context = when {
        g.page!=Page.BOARD -> Context.MENU
        g.session.ready -> Context.PITCH
        g.session.busy || g.session.isCpu -> Context.PLAYBACK
        else -> Context.MENU
    }

    fun move(direction:Direction) {
        if ((direction==Direction.DOWN || direction==Direction.UP) &&
            scrollPage?.invoke(direction==Direction.DOWN)==true) return
        val dir = when(direction) {
            Direction.LEFT -> FocusDirection.Left
            Direction.RIGHT -> FocusDirection.Right
            Direction.UP -> FocusDirection.Up
            Direction.DOWN -> FocusDirection.Down
            Direction.FORWARD -> FocusDirection.Next
            Direction.BACKWARD -> FocusDirection.Previous
        }
        if (focus?.invoke(dir)!=true) focus?.invoke(if(direction==Direction.UP || direction==Direction.LEFT)
            FocusDirection.Previous else FocusDirection.Next)
    }

    fun play(g:Game,event:Input) {
        val s=g.session
        val dir=event.direction
        when(event.action) {
            Action.THROW -> g.pressed(event.seconds)
            Action.SKIP -> if (g.pitch==null && s.mode!=Session.Mode.REPLAY) s.skip()
            Action.MENU,Action.BACK -> g.back()
            Action.VIEW -> if (s.ready && s.stroke.phase==TimedThrow.Phase.THROW) {
                wide=!wide
                s.aim("setWide",if(wide) obj("box" to obj("left" to 12,"top" to 42,"right" to 388,"bottom" to 222)) else obj())
            }
            Action.AIM -> s.aim("nudgeTarget",obj("dx" to dir.x*.05,"dy" to dir.y*.05))
            Action.STAND -> {
                val seat=s.state.child("aim").child("thrower")
                s.aim("setStance",obj("x" to seat.num("x")+dir.x*.1,"y" to seat.num("y")+dir.y*.1))
            }
            Action.PLAN -> if(dir.y!=0) row=(row-dir.y).coerceIn(0,1)
                else s.aim(if(row==0)"stepArc" else "stepSide",obj("step" to dir.x))
            Action.ARC,Action.SIDE -> s.aim(if(event.action==Action.ARC)"stepArc" else "stepSide",obj("step" to event.step))
            Action.STEP_TARGET -> stepTarget(s,event.step)
            else -> Unit
        }
    }

    private fun stepTarget(s:Session,step:Int) {
        if (!s.ready) return
        val marker=s.state.child("aim").child("marker")
        val side=s.need.child("setup").str("side","A")
        val items=s.state.items("items").filter { !it.optBoolean("toppled") && it.str("kind")=="kubb" && it.str("team")!=side }
            .ifEmpty { s.state.items("items").filter { it.str("kind")=="king" } }
        if (items.isEmpty()) return
        val camera=s.state.child("camera")
        fun screen(x:Double,y:Double)=x*camera.num("rx",1.0)+y*camera.num("ry")
        val sorted=items.sortedBy { screen(it.num("x"),it.num("y"))*step }
        val x=marker.num("x")
        val y=marker.num("y")
        val nearest=sorted.minBy { hypot(it.num("x")-x,it.num("y")-y) }
        val next=if(hypot(nearest.num("x")-x,nearest.num("y")-y)<.3)
            sorted[(sorted.indexOf(nearest)+1)%sorted.size]
        else sorted.firstOrNull { step*(screen(it.num("x"),it.num("y"))-screen(x,y))>0 } ?: sorted.first()
        s.aim("setTarget",obj("x" to next.num("x"),"y" to next.num("y"),"snap" to true))
    }
}

internal val LocalControls = staticCompositionLocalOf<Controls?> { null }

@Composable internal fun Modifier.ring(action:()->Unit):Modifier {
    val controls=LocalControls.current ?: return this
    val current by rememberUpdatedState(action)
    val invoke=remember { { current() } }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(controls) {
        onDispose { if(controls.select===invoke)controls.select=null }
    }
    return onFocusChanged {
        focused=it.isFocused
        if (focused) controls.select=invoke
        else if (controls.select===invoke) controls.select=null
    }.drawWithContent {
        drawContent()
        if (focused && controls.source !in listOf(Source.TOUCH,Source.MOUSE)) {
            drawRoundRect(Color.White,cornerRadius=CornerRadius(7.dp.toPx()),style=Stroke(12.dp.toPx()))
            drawRoundRect(Color(0xff1462c4),cornerRadius=CornerRadius(7.dp.toPx()),style=Stroke(8.dp.toPx()))
        }
    }
}
@Composable internal fun Modifier.woodClick(onClick:()->Unit) = ring(onClick).clickable(onClick=onClick)
