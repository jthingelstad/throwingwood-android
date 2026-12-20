package com.throwingwood.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.MotionEvent
import com.throwingwood.input.Direction.*

private fun family(device: InputDevice?) = when (device?.vendorId) {
    0x054c -> Source.PLAYSTATION
    0x057e -> Source.SWITCH
    else -> Source.XBOX
}

class Controller {
    private val axes = mutableMapOf<Int,Axes>()
    fun key(event:KeyEvent,accept:(Press)->Unit):Boolean {
        // A hardware keyboard's arrows also arrive as SOURCE_DPAD: those stay the keyboard's.
        val pad = event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
            (event.isFromSource(InputDevice.SOURCE_DPAD) && !event.isFromSource(InputDevice.SOURCE_KEYBOARD))
        if (!pad) return false
        val control = when(event.keyCode) {
            KEYCODE_BUTTON_A -> Control.SOUTH
            KEYCODE_BUTTON_B -> Control.EAST
            KEYCODE_BUTTON_Y -> Control.NORTH
            KEYCODE_BUTTON_START -> Control.START
            KEYCODE_BUTTON_L1 -> Control.LB
            KEYCODE_BUTTON_R1 -> Control.RB
            KEYCODE_BUTTON_R2 -> Control.TRIGGER
            KEYCODE_DPAD_UP,KEYCODE_DPAD_DOWN,KEYCODE_DPAD_LEFT,KEYCODE_DPAD_RIGHT -> Control.DPAD
            else -> return false
        }
        // Some pads send a digital R2 in addition to the analog axis.
        if(control==Control.TRIGGER && (event.device?.getMotionRange(MotionEvent.AXIS_RTRIGGER)!=null ||
                event.device?.getMotionRange(MotionEvent.AXIS_GAS)!=null)) return true
        val dir = when(event.keyCode) {
            KEYCODE_DPAD_UP -> UP
            KEYCODE_DPAD_DOWN -> DOWN
            KEYCODE_DPAD_LEFT -> LEFT
            KEYCODE_DPAD_RIGHT -> RIGHT
            else -> FORWARD
        }
        if (event.action==ACTION_DOWN) accept(Press(control,family(event.device),event.eventTime*.001,dir,event.repeatCount>0))
        return true
    }
    fun motion(e:MotionEvent,accept:(Press)->Unit):Boolean {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || e.action!=MotionEvent.ACTION_MOVE) return false
        val state=axes.getOrPut(e.deviceId) { Axes() }
        for (n in 0..e.historySize) {
            val latest=n==e.historySize
            val t=if(latest)e.eventTime else e.getHistoricalEventTime(n)
            fun axis(id:Int,control:Control,vertical:Boolean=false) {
                val value=if(latest)e.getAxisValue(id) else e.getHistoricalAxisValue(id,n)
                state.axis(control,vertical,value,family(e.device),t*.001)?.let(accept)
            }
            axis(MotionEvent.AXIS_X,Control.LEFT_STICK)
            axis(MotionEvent.AXIS_Y,Control.LEFT_STICK,true)
            axis(MotionEvent.AXIS_Z,Control.RIGHT_STICK)
            axis(MotionEvent.AXIS_RZ,Control.RIGHT_STICK,true)
            axis(MotionEvent.AXIS_HAT_X,Control.DPAD)
            axis(MotionEvent.AXIS_HAT_Y,Control.DPAD,true)
            axis(if(e.device?.getMotionRange(MotionEvent.AXIS_RTRIGGER)!=null)MotionEvent.AXIS_RTRIGGER
                else MotionEvent.AXIS_GAS,Control.TRIGGER)
        }
        return true
    }
}
