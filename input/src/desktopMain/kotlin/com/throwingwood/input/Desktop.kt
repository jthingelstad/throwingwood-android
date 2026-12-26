package com.throwingwood.input

import java.awt.event.KeyEvent
import java.awt.event.KeyEvent.*
import com.throwingwood.input.Direction.*

/** AWT reports epoch milliseconds. Convert the event, preserving time spent queued. */
private val anchorMillis=System.currentTimeMillis()
private val anchorSeconds=System.nanoTime()*1e-9
fun eventSeconds(millis:Long) = anchorSeconds + (millis-anchorMillis)*.001
fun mouse(millis:Long) = Press(Control.CLICK, Source.MOUSE, eventSeconds(millis))

class Keyboard {
    private val down = mutableSetOf<Int>()
    fun reset() = down.clear()
    fun dispatch(event:KeyEvent,accept:(Press)->Unit,fullscreen:()->Unit):Boolean {
        val key=event.keyCode
        if(key==VK_F11 || key==VK_ENTER && event.isAltDown) {
            if(event.id==KEY_PRESSED && down.add(key))fullscreen()
            if(event.id==KEY_RELEASED)down.remove(key)
            return true
        }
        val releasing=event.id==KEY_RELEASED && key in down
        val press=read(event) ?: return releasing
        accept(press)
        return true
    }

    private fun read(event: KeyEvent): Press? {
        val key = event.keyCode
        if (event.id == KEY_RELEASED) down.remove(key)
        if (event.id != KEY_PRESSED || event.isMetaDown || event.isControlDown || event.isAltDown) return null
        val control = control(key) ?: return null
        val direction = direction(key, event.isShiftDown)
        return Press(control,Source.KEYBOARD,eventSeconds(event.`when`),direction,!down.add(key))
    }

    companion object {
        /**
         * Whether a key sends the text field being typed in, as the web's `submit` does
         * (DesktopKeysContractTest holds it to the web's key table). Alt+Enter stays full screen.
         */
        fun submits(key:Int):Boolean = key==VK_ENTER

        /**
         * The control an AWT key code presses (DesktopKeysContractTest holds these to the
         * web's key table), or null for a key the game does not read.
         */
        fun control(key:Int):Control? = when(key) {
            VK_SPACE -> Control.SPACE
            VK_ENTER -> Control.ENTER
            VK_ESCAPE -> Control.ESC
            VK_TAB -> Control.TAB
            VK_PAGE_UP -> Control.PAGE_UP
            VK_PAGE_DOWN -> Control.PAGE_DOWN
            VK_UP,VK_DOWN,VK_LEFT,VK_RIGHT -> Control.ARROWS
            VK_W,VK_A,VK_S,VK_D -> Control.WASD
            VK_R -> Control.R
            VK_F -> Control.F
            VK_Q -> Control.Q
            VK_E -> Control.E
            VK_V -> Control.V
            else -> null
        }
        fun direction(key:Int,shift:Boolean):Direction = when(key) {
            VK_UP,VK_W -> UP
            VK_DOWN,VK_S -> DOWN
            VK_LEFT,VK_A -> LEFT
            VK_RIGHT,VK_D -> RIGHT
            else -> if(shift) BACKWARD else FORWARD
        }
    }
}

class Gamepads : AutoCloseable {
    private external fun start():Boolean
    private external fun ticks():Long
    private external fun next(event:LongArray):Boolean
    private external fun stop()
    external fun preferredLanguages():Array<String>?
    var localeChanged:()->Unit={}
    init {
        // Windows resolves a DLL's imports from the program's folder and PATH, not from
        // the folder of the DLL that imports them. Loading SDL3.dll from java.library.path
        // first lets gamepads.dll bind to that copy, the one shipped beside it.
        if (System.getProperty("os.name").startsWith("Windows")) runCatching { System.loadLibrary("SDL3") }
        System.loadLibrary("gamepads")
        check(start())
    }
    // SDL_GetTicksNS and SDL event timestamps have a common monotonic origin.
    private val origin = System.nanoTime()-ticks()
    private val event = LongArray(6)
    private val axes = mutableMapOf<Long,Axes>()
    private val repeats = mutableMapOf<Long,Repeater>()
    private fun repeater(id:Long) = repeats.getOrPut(id) { Repeater() }

    /** Reads the queued events, then the repeats of held directions that fell due. */
    fun poll(accept:(Press)->Unit) {
        while (next(event)) {
            val id=event[0]
            val source=when(event[1].toInt()) {
                -2 -> { localeChanged(); continue }
                -1 -> { axes.remove(id); repeats.remove(id); continue }
                1 -> Source.PLAYSTATION
                2 -> Source.SWITCH
                else -> Source.XBOX
            }
            val t=(origin+event[2])*1e-9
            val code=event[4].toInt()
            val press = if (event[3]!=0L) {
                val control=when(code) {
                    0,1 -> Control.LEFT_STICK
                    2,3 -> Control.RIGHT_STICK
                    5 -> Control.TRIGGER
                    else -> continue
                }
                axes.getOrPut(id) { Axes(repeater(id)) }.axis(control,code==1 || code==3,event[5]/32767f,source,t)
            } else if (event[5]==0L) {
                repeats[id]?.up(Control.DPAD to code)
                continue
            } else when(code) { // SDL_GamepadButton positions
                0 -> Press(Control.SOUTH,source,t)
                1 -> Press(Control.EAST,source,t)
                2 -> Press(Control.WEST,source,t)
                3 -> Press(Control.NORTH,source,t)
                6 -> Press(Control.START,source,t)
                9 -> Press(Control.LB,source,t)
                10 -> Press(Control.RB,source,t)
                in 11..14 -> Press(Control.DPAD,source,t,listOf(UP,DOWN,LEFT,RIGHT)[code-11])
                    .also { repeater(id).down(Control.DPAD to code,it) }
                else -> null
            }
            if (press!=null) accept(press)
        }
        val now=(origin+ticks())*1e-9
        for (r in repeats.values) r.due(now).forEach(accept)
    }
    override fun close() = stop()
}
