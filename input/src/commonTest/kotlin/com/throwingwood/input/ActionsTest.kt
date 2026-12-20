package com.throwingwood.input

import kotlin.test.*

class ActionsTest {
    private fun Control.at(context:Context,repeat:Boolean=false)=Press(this,Source.KEYBOARD,12.75,repeat=repeat).resolve(context)?.action

    @Test fun threeTapsAndSkipAreDifferent() {
        for (control in listOf(Control.SPACE,Control.ENTER,Control.CLICK,Control.SOUTH,Control.TRIGGER,Control.THROW)) {
            assertEquals(Action.THROW,control.at(Context.PITCH))
            assertNull(control.at(Context.PITCH,true))
        }
        assertEquals(Action.SKIP,Control.SOUTH.at(Context.PLAYBACK))
        assertEquals(Action.SKIP,Control.SPACE.at(Context.PLAYBACK))
        assertNull(Control.ENTER.at(Context.PLAYBACK))
        assertNull(Control.TRIGGER.at(Context.PLAYBACK))
        assertNull(Control.TRIGGER.at(Context.MENU))
        assertEquals(Action.SELECT,Control.SOUTH.at(Context.MENU))
    }
    @Test fun sticksAndBumpersAreContextual() {
        assertEquals(Action.FOCUS,Control.LEFT_STICK.at(Context.MENU))
        assertEquals(Action.FOCUS,Control.DPAD.at(Context.MENU))
        assertEquals(Action.PLAN,Control.DPAD.at(Context.PITCH))
        assertEquals(Action.AIM,Control.LEFT_STICK.at(Context.PITCH))
        assertEquals(Action.STAND,Control.RIGHT_STICK.at(Context.PITCH))
        assertEquals(Action.STEP_TARGET,Control.RB.at(Context.PITCH))
        assertEquals(Action.NEXT,Control.RB.at(Context.MENU))
        assertEquals(Action.PREVIOUS,Control.LB.at(Context.MENU))
        assertEquals(Action.NEXT,Control.PAGE_DOWN.at(Context.MENU))
        assertEquals(Action.PREVIOUS,Control.PAGE_UP.at(Context.MENU))
        assertEquals(Action.VIEW,Control.NORTH.at(Context.PITCH))
        assertEquals(Action.VIEW,Control.V.at(Context.PITCH))
    }
    @Test fun triggerIsOneTapUntilReleased() {
        val axes=Axes()
        fun pull(value:Float)=axes.axis(Control.TRIGGER,false,value,Source.XBOX,17.125)
        assertEquals(17.125,pull(.6f)?.seconds)
        assertNull(pull(.45f))
        assertNull(pull(1f))
        assertNull(pull(0f))
        assertEquals(Action.THROW,pull(1f)?.resolve(Context.PITCH)?.action)
    }
    @Test fun calibrationCountsLastSixOnceEach() {
        val check=LatencyCheck(30.0)
        assertNull(check.result())
        for (i in 0..7) {
            check.tap(check.mark(i)+if(i<2).30 else .08)
            check.tap(check.mark(i)+.10)
        }
        assertEquals(8,check.count)
        assertEquals(.08,check.result()!!.correction,1e-8)
        assertFalse(check.result()!!.uneven)
        assertTrue(check.done(check.mark(7)+.45))
    }
}
