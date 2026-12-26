package com.throwingwood.input

import com.throwingwood.input.Action.*

enum class Source { TOUCH, MOUSE, KEYBOARD, XBOX, PLAYSTATION, SWITCH, STEAM_DECK }
enum class Context { PITCH, PLAYBACK, MENU }
enum class Direction(val x: Int, val y: Int) {
    LEFT(-1,0), RIGHT(1,0), UP(0,1), DOWN(0,-1), FORWARD(0,0), BACKWARD(0,0)
}
enum class Control {
    THROW, DRAG, TWO_FINGERS, SLIDER, TAP, BACK, MENU, VIEW, SWIPE,
    CLICK, SPACE, ENTER, ARROWS, WASD, R, F, Q, E, ESC, V, TAB, PAGE_UP, PAGE_DOWN,
    SOUTH, EAST, WEST, NORTH, START, TRIGGER, LEFT_STICK, RIGHT_STICK, LB, RB, DPAD
}
enum class Action {
    THROW, AIM, STEP_TARGET, STAND, PLAN, ARC, SIDE, SKIP, BACK, MENU, VIEW, MOVES, FOCUS, SELECT, NEXT, PREVIOUS
}

/** One binding table. Each column describes what a physical control means in that context.
 * A missing binding consumes no action (in particular RT never skips or selects). */
private data class Binding(val pitch: Action?, val playback: Action?, val menu: Action?)
private val bindings = run {
    mapOf(
        Control.THROW to Binding(THROW,null,null),
        Control.DRAG to Binding(AIM,null,null),
        Control.TWO_FINGERS to Binding(STAND,null,null),
        Control.SLIDER to Binding(PLAN,null,null),
        Control.TAP to Binding(THROW,SKIP,SELECT),
        Control.BACK to Binding(BACK,BACK,BACK),
        Control.MENU to Binding(MENU,MENU,null),
        Control.VIEW to Binding(VIEW,null,null),
        Control.SWIPE to Binding(null,null,NEXT),
        Control.CLICK to Binding(THROW,null,SELECT),
        Control.SPACE to Binding(THROW,SKIP,SELECT),
        Control.ENTER to Binding(THROW,null,SELECT),
        Control.ARROWS to Binding(AIM,null,FOCUS),
        Control.WASD to Binding(STAND,null,null),
        Control.R to Binding(ARC,null,null),
        Control.F to Binding(ARC,null,null),
        Control.Q to Binding(SIDE,null,null),
        Control.E to Binding(SIDE,null,null),
        Control.ESC to Binding(MENU,MENU,BACK),
        Control.V to Binding(VIEW,null,null),
        Control.TAB to Binding(FOCUS,FOCUS,FOCUS),
        Control.PAGE_UP to Binding(null,null,PREVIOUS),
        Control.PAGE_DOWN to Binding(null,null,NEXT),
        Control.SOUTH to Binding(THROW,SKIP,SELECT),
        Control.TRIGGER to Binding(THROW,null,null),
        Control.EAST to Binding(BACK,BACK,BACK),
        Control.NORTH to Binding(VIEW,null,null),
        // Power Kubb's moves; the same press puts them away again (Controls.closesMoves)
        Control.WEST to Binding(MOVES,null,null),
        Control.START to Binding(MENU,MENU,MENU),
        Control.LEFT_STICK to Binding(AIM,null,FOCUS),
        Control.RIGHT_STICK to Binding(STAND,null,null),
        Control.LB to Binding(STEP_TARGET,null,PREVIOUS),
        Control.RB to Binding(STEP_TARGET,null,NEXT),
        Control.DPAD to Binding(PLAN,null,FOCUS)
    )
}

data class Press(val control: Control, val source: Source, val seconds: Double,
                 val direction: Direction = Direction.FORWARD, val repeat: Boolean = false) {
    fun resolve(context: Context): Input? {
        val binding = bindings.getValue(control)
        val action = when(context) {
            Context.PITCH -> binding.pitch
            Context.PLAYBACK -> binding.playback
            Context.MENU -> binding.menu
        } ?: return null
        if (repeat && action !in listOf(Action.FOCUS,Action.AIM,Action.STAND,Action.PLAN,Action.ARC,Action.SIDE)) return null
        val step = when (control) {
            Control.F, Control.Q, Control.LB -> -1
            Control.R, Control.E, Control.RB -> 1
            else -> direction.x
        }
        return Input(if (control==Control.SWIPE && step<0) Action.PREVIOUS else action,source,seconds,direction,step)
    }
}
data class Input(val action: Action, val source: Source, val seconds: Double, val direction: Direction, val step: Int)

/** What the buttons are called. [pictures] holds Steam's own drawings of them, by label:
 * PNG files, in order (two for the shoulders); a label without one is written out. */
data class Glyphs(val south:String,val east:String,val north:String,val west:String,val trigger:String,val menu:String,val shoulders:String,
                  val pictures:Map<String,List<String>> = emptyMap()) {
    /** Every button that throws. */
    val throws get()=listOf(south,trigger).filter { it.isNotBlank() }.distinct().joinToString(" / ")
}
val Source.glyphs: Glyphs? get() = when(this) {
    Source.PLAYSTATION -> Glyphs("×","○","△","□","R2","☰","L1 R1")
    Source.SWITCH -> Glyphs("B","A","X","Y","ZR","+","L R")
    Source.XBOX -> Glyphs("A","B","Y","X","RT","☰","LB RB")
    Source.STEAM_DECK -> Glyphs("A","B","Y","X","R2","☰","L1 R1")
    else -> null
}

/** A held stick or d-pad direction repeats as on the web (inputs.js): the first repeat
 * [delay] seconds after the press, then one every [rate] seconds while it stays held. Only
 * directions repeat. A repeat carries the time it fell due and `repeat = true`, which
 * [Press.resolve] lets through only for focus, aim, stand and the plan. */
class Repeater(private val delay:Double=.34,private val rate:Double=.11) {
    private class Held(val press:Press,var next:Double)
    private val held = mutableMapOf<Any,Held>()
    val holding get() = held.isNotEmpty()
    fun down(key:Any,press:Press) { held[key]=Held(press,press.seconds+delay) }
    fun up(key:Any) { held.remove(key) }
    fun clear() = held.clear()
    fun due(now:Double):List<Press> = held.values.filter { it.next<=now }.map {
        it.next=now+rate
        it.press.copy(seconds=now,repeat=true)
    }
}

/** Analog edges use hysteresis, especially RT. Never synthesize timed taps.
 * With a [repeater], a stick or hat held past the threshold repeats its direction. */
class Axes(private val repeater:Repeater?=null) {
    private val held = mutableMapOf<Pair<Control,Boolean>,Int>()
    fun axis(control:Control,vertical:Boolean,value:Float,source:Source,time:Double): Press? {
        val key = control to vertical
        val previous = held[key] ?: 0
        val sign = when {
            value > .5f -> 1
            value < -.5f -> -1
            kotlin.math.abs(value) < .25f -> 0
            else -> previous
        }
        held[key] = sign
        if (sign == previous) return null
        repeater?.up(key)
        if (sign == 0) return null
        val dir = if (vertical) {
            if (sign>0) Direction.DOWN else Direction.UP
        } else if (sign>0) Direction.RIGHT else Direction.LEFT
        return Press(control,source,time,dir).also { if (control!=Control.TRIGGER) repeater?.down(key,it) }
    }
}
