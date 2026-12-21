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
    @Test fun holdingTheTriggerThroughAMenuNeverSelectsOrRepeats() {
        val repeat=Repeater()
        val axes=Axes(repeat)
        fun pull(value:Float)=axes.axis(Control.TRIGGER,false,value,Source.XBOX,1.0)
        assertEquals(Action.THROW,pull(1f)?.resolve(Context.PITCH)?.action)
        repeat.clear()
        assertNull(pull(1f)?.resolve(Context.MENU))
        assertNull(pull(1f)?.resolve(Context.PITCH))
        assertNull(pull(0f))
        assertEquals(Action.THROW,pull(1f)?.resolve(Context.PITCH)?.action)
        assertEquals(Action.PREVIOUS,Control.PAGE_UP.at(Context.MENU))
        assertEquals(Action.NEXT,Control.PAGE_DOWN.at(Context.MENU))
        assertNull(Control.PAGE_DOWN.at(Context.MENU,true))
        assertNull(Control.PAGE_UP.at(Context.PITCH))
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
    @Test fun startOpensMenusAndEscStaysBack() {
        assertEquals(Action.MENU,Control.START.at(Context.MENU))
        assertEquals(Action.MENU,Control.START.at(Context.PITCH))
        assertEquals(Action.MENU,Control.START.at(Context.PLAYBACK))
        assertEquals(Action.BACK,Control.ESC.at(Context.MENU))
        assertEquals(Action.MENU,Control.ESC.at(Context.PITCH))
        assertNull(Control.START.at(Context.MENU,true))
    }
    @Test fun heldDirectionsRepeatAtTheWebsPace() {
        val repeater=Repeater()
        val axes=Axes(repeater)
        fun stick(value:Float,time:Double,control:Control=Control.LEFT_STICK)=axes.axis(control,true,value,Source.XBOX,time)
        val first=stick(-.8f,10.0)!!
        assertEquals(Direction.UP,first.direction)
        assertFalse(first.repeat)
        assertNull(stick(-.9f,10.2))
        assertTrue(repeater.due(10.339).isEmpty())
        val repeat=repeater.due(10.34).single()
        assertTrue(repeat.repeat)
        assertEquals(10.34,repeat.seconds)
        assertEquals(Direction.UP,repeat.direction)
        assertEquals(Action.FOCUS,repeat.resolve(Context.MENU)?.action)
        assertEquals(Action.AIM,repeat.resolve(Context.PITCH)?.action)
        assertTrue(repeater.due(10.44).isEmpty())
        assertEquals(1,repeater.due(10.45).size)
        // back past the threshold's hysteresis is still held; the middle releases it
        assertNull(stick(-.4f,10.5))
        assertEquals(1,repeater.due(10.56).size)
        assertNull(stick(.1f,10.6))
        assertFalse(repeater.holding)
        assertTrue(repeater.due(20.0).isEmpty())
        // straight across to the other side starts a new hold
        stick(-.8f,11.0); assertNotNull(stick(.8f,11.1))
        assertTrue(repeater.due(11.43).isEmpty())
        assertEquals(Direction.DOWN,repeater.due(11.44).single().direction)
        stick(0f,11.5)
        // the right trigger never repeats, so a held throw is one tap
        assertNotNull(stick(1f,12.0,Control.TRIGGER))
        assertFalse(repeater.holding)
        // a d-pad button held, then released
        repeater.down("dpad",Press(Control.DPAD,Source.XBOX,13.0,Direction.RIGHT))
        assertEquals(Action.PLAN,repeater.due(13.34).single().resolve(Context.PITCH)?.action)
        repeater.up("dpad")
        assertTrue(repeater.due(14.0).isEmpty())
        // a repeat of a button that is not a direction resolves to nothing
        assertNull(Press(Control.SOUTH,Source.XBOX,15.0,repeat=true).resolve(Context.MENU))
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
