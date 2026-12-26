package com.throwingwood.app

import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import com.throwingwood.engine.*
import com.throwingwood.input.*
import com.throwingwood.renderer.*
import kotlin.math.*

class Controls(initial:Source) {
    var source by mutableStateOf(initial)
    /** The labels Steam Input gives, while it reads the controllers: the player's own bindings. */
    var steamGlyphs by mutableStateOf<Glyphs?>(null)
    var steamPlaying by mutableStateOf<Glyphs?>(null)
    /** What the controls of the pitch are called, for a menu page that explains them. */
    val playing get()=source.glyphs?.let { steamPlaying ?: it }
    /** The labels of the controller in use, or null for touch, mouse and keyboard. */
    val glyphs get()=source.glyphs?.let { steamGlyphs ?: it }
    /** The desktop marks its buttons with the keys that press them; a phone with a controller does not. */
    var namesKeys=false
    /** What a button's mark says while a keyboard or a controller is in use (the web's inputs.ts `glyph`), or null. */
    fun mark(key:String,pad:(Glyphs)->String):String? = if(!namesKeys)null else glyphs?.let(pad) ?: key.takeIf {source==Source.KEYBOARD}
    var row by mutableIntStateOf(0)
    var changePage: ((Boolean) -> Boolean)? = null
    var select: (() -> Unit)? = null
    /** Puts the focus on the page's main way on, where the first move from nowhere goes. */
    var lead: (() -> Boolean)? = null
    var focus: ((FocusDirection) -> Boolean)? = null
    /** The button that had the focus last, and the one a card that just went was opened from. */
    internal var held:Held?=null
    internal var opener:Held?=null
    /** What left and right do on a focused control that has a use for them (Home's modes). */
    var sideways: ((Int) -> Unit)? = null
    var clear: (() -> Unit)? = null
    var scrollPage: ((Boolean) -> Boolean)? = null
    /** The text field with the focus, or null: a key typed there is a letter, not a control. */
    var typing:Any?=null
    /** What Enter does in the focused field (the desktop's key dispatcher calls it), or null. */
    var submit:(()->Unit)?=null
    fun reset() { row=0; clear?.invoke() }

    fun context(g:Game):Context = when {
        g.page!=Page.BOARD || g.session.mode==Session.Mode.REPLAY || g.meter?.busy==true -> Context.MENU
        g.session.ready -> Context.PITCH
        g.session.busy || g.session.isCpu -> Context.PLAYBACK
        // a racer whose baton is in the air: a press too soon for the next throw picks nothing on the page
        racing(g) -> Context.PLAYBACK
        else -> Context.MENU
    }

    private fun racing(g:Game):Boolean {
        val s=g.session
        val me=g.racer ?: return false
        return s.racing && s.mode!=Session.Mode.WATCH && !s.raceHeld && s.kind!="over" && s.variant.lane(me).let {it.isNull("out") && it.isNull("time")}
    }

    fun move(direction:Direction) {
        if (select==null) {
            val back=opener
            opener=null
            if(back!=null && runCatching {back.focus.requestFocus()}.getOrDefault(false)) return
            if(lead?.invoke()==true) return
        }
        if ((direction==Direction.DOWN || direction==Direction.UP) &&
            scrollPage?.invoke(direction==Direction.DOWN)==true) return
        val turn=sideways
        if (turn!=null && (direction==Direction.LEFT || direction==Direction.RIGHT)) {
            turn(if(direction==Direction.LEFT)-1 else 1)
            return
        }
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
            // bots being watched keep their own pace, as no Skip shows there; on a shared pitch it cuts
            // short what is played to this player, never the match
            Action.SKIP -> if (!s.racing && s.mode!=Session.Mode.REPLAY && s.mode!=Session.Mode.WATCH && (g.pitch==null || s.busy)) s.skip()
            Action.MENU -> menu(g)
            Action.BACK -> g.back()
            Action.MOVES -> g.meter?.let { if(it.canBuy)it.toggle() }
            // the whole pitch, or the engine's closer camera
            Action.VIEW -> { s.view.on=!s.view.on;s.changed() }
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

    /** The button that opened Power Kubb's moves puts them away, or an aimed one back among them:
     *  with the moves out the controls are a menu's, where it does nothing else. True: it did. */
    fun closesMoves(g:Game,p:Press):Boolean {
        val meter=g.meter
        if(p.control!=Control.WEST || p.repeat || g.page!=Page.BOARD || meter?.busy!=true) return false
        meter.toggle()
        return true
    }

    /** Start / Menu, as the web's: Home opens Settings (the web's gear), and so does the lobby,
     *  which has no menu of its own here; the board and the end card open the pitch menu, and
     *  Start again closes it. Elsewhere it does nothing (Back leaves). */
    fun menu(g:Game) {
        when(g.page) {
            Page.PLAY,Page.PITCHES,Page.LOCKER,Page.BADGES,Page.YOU,Page.MODE_GAMES,Page.LOBBY -> g.push(Page.SETTINGS)
            Page.BOARD,Page.MENU -> g.back()
            Page.END -> g.push(Page.MENU)
            else -> Unit
        }
    }

    /** Moves the proposed penalty kubb one step (0.05 m) from where it is, starting at the
     *  engine's proposal, within the need's bounds: the web's movePunishment. A mode's kubb slides
     *  along its line, past a taken stretch. False when no kubb waits for this player to place it. */
    fun placePenalty(s:Session,dir:Direction):Boolean {
        if (!s.placing) return false
        val at=s.cursor ?: return false
        s.place(at.num("x")+.05*dir.x,at.num("y")+.05*dir.y,step=true)
        return true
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

/** A button's focus. A card over its page takes the page's buttons away for as long as it stands:
 *  the one it was opened from has the focus again when the card goes, so the page keeps its place. */
internal class Held {val focus=FocusRequester();var under=false}
@Composable internal fun rememberHeld():Held {
    val controls=LocalControls.current
    val inert=LocalInert.current
    val held=remember {Held()}
    SideEffect {
        if(inert) {if(controls?.held===held) {held.under=true;controls.held=null}}
        else if(held.under) {held.under=false;controls?.opener=held}
    }
    return held
}
@Composable internal fun Modifier.ring(held:Held,action:()->Unit):Modifier {
    val controls=LocalControls.current ?: return this
    val current by rememberUpdatedState(action)
    val invoke=remember { { current() } }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(controls) {
        onDispose { if(controls.select===invoke)controls.select=null }
    }
    val measurer=rememberTextMeasurer()
    val ink=Ink;val paper=Paper
    val mark=if(focused)controls.mark("Enter") {it.south} else null
    val pictures=mark?.let {keyPictures(it)}
    val bleed=if(focused)Modifier.zIndex(1f) else Modifier
    return then(bleed).onFocusChanged {
        focused=it.isFocused
        if (focused) {controls.select=invoke;controls.held=held}
        else if (controls.select===invoke) controls.select=null
    }.drawWithContent {
        drawContent()
        if (focused && controls.source !in listOf(Source.TOUCH,Source.MOUSE)) {
            // around the button, not over it: a text button is no bigger than its word
            // ink with a light line inside it: one or the other shows on any scene and on paper
            fun line(out:Float,color:Color)=drawRoundRect(color,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),
                CornerRadius(min(size.minDimension/2,10.dp.toPx())+out),Stroke(3.dp.toPx()))
            line(1.5.dp.toPx(),paper)
            line(4.5.dp.toPx(),ink)
            if(mark!=null) {
                val middle=Offset(size.width-4.dp.toPx(),2.dp.toPx())
                if(pictures!=null)pictures.firstOrNull()?.let {picture->
                    val side=28.dp.toPx()
                    drawImage(picture,dstOffset=androidx.compose.ui.unit.IntOffset((middle.x-side/2).toInt(),(middle.y-side/2).toInt()),
                        dstSize=androidx.compose.ui.unit.IntSize(side.toInt(),side.toInt()))
                } else {
                    val word=measurer.measure(mark,TextStyle(paper,14.sp,FontWeight.ExtraBold,fontFamily=Body))
                    val high=26.dp.toPx();val wide=max(high,word.size.width+14.dp.toPx())
                    val round=if(controls.glyphs!=null)high/2 else 6.dp.toPx()
                    // a long word stays inside the card its button fills
                    val middle=Offset(min(middle.x,size.width+12.dp.toPx()-wide/2),middle.y)
                    for((out,color) in listOf(2.dp.toPx() to ink,0f to paper,-2.dp.toPx() to ink))
                        drawRoundRect(color,Offset(middle.x-wide/2-out,middle.y-high/2-out),Size(wide+2*out,high+2*out),CornerRadius(round+out))
                    drawText(word,topLeft=Offset(middle.x-word.size.width/2,middle.y-word.size.height/2))
                }
            }
        }
    }
}
@Composable internal fun Modifier.woodClick(onClick:()->Unit):Modifier {
    val held=rememberHeld()
    return if(LocalInert.current)this else ring(held,onClick).focusRequester(held.focus).clickable(onClick=onClick)
}
