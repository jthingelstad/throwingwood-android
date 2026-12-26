package com.throwingwood.input

import kotlin.test.*

class HandStrokeTest {
    private val dial=HandTiming(104.02593552449795,40.0,54.0,240.0,
        97.02593552449795,111.02593552449795,26.0,54.0,30.0)

    @Test fun liveRepeatUsesTheEventTimestampAtEveryFrameRate() {
        // v4.0.18, tests/fixtures/baseball-hand.json "repeat".
        for(rate in listOf(10,30,120)) for((source,control) in listOf(
            Source.TOUCH to Control.TAP,Source.MOUSE to Control.CLICK,Source.KEYBOARD to Control.SPACE,
            Source.XBOX to Control.SOUTH,Source.PLAYSTATION to Control.TRIGGER,Source.SWITCH to Control.SOUTH)) {
            val h=HandStroke()
            var frame=12.0
            fun press(time:Double):Hand? {
                while(frame<time) {
                    assertFalse(h.expire(frame-.024,frame))
                    h.arm(frame)
                    frame+=1.0/rate
                }
                val event=assertNotNull(Press(control,source,time).resolve(Context.PITCH))
                assertEquals(Action.THROW,event.action)
                return h.press(event.seconds,dial,.024)
            }
            assertNull(press(12.0))
            assertNull(Press(control,source,13.0,repeat=true).resolve(Context.PITCH))
            assertNull(press(13.948))
            val raw=assertNotNull(press(14.548))
            assertEquals(103.896,raw.back,1e-9)
            assertEquals(40.104,raw.stop,1e-9)
            assertEquals(HandStroke.Step.THROW,h.step)
        }
    }

    @Test fun heldTriggerAndDirectionRepeatsCannotThrow() {
        val repeater=Repeater()
        val axes=Axes(repeater)
        fun pull(value:Float,t:Double)=axes.axis(Control.TRIGGER,false,value,Source.XBOX,t)
        assertNotNull(pull(.8f,1.0))
        assertNull(pull(.85f,2.0))
        assertNull(pull(.35f,3.0))
        axes.axis(Control.DPAD,true,.9f,Source.XBOX,3.2)
        assertEquals(listOf(Action.PLAN),repeater.due(4.0).mapNotNull { it.resolve(Context.PITCH)?.action })
        assertNull(pull(.1f,4.2))
        assertNotNull(pull(.8f,5.0))
    }

    @Test fun guideWaitsForEachMarkAndIgnoresPrematurePresses() {
        val h=HandStroke()
        h.press(1.0,dial,guide=true)
        assertNull(h.press(1.2,dial))
        assertEquals(-dial.back,h.arm(3.5))
        assertFalse(h.expire(3.5))
        assertNull(h.press(3.5,dial))
        assertNull(h.press(3.6,dial))
        assertEquals(dial.stop,h.arm(4.7))
        assertEquals(Hand(dial.back,dial.stop),h.press(4.7,dial))
    }

    @Test fun earlyLateAndInterruptedSwingsSpendNothing() {
        val h=HandStroke()
        h.press(1.0,dial)
        assertNull(h.press(1.2,dial))
        assertEquals("start",h.miss)
        h.press(2.0,dial)
        assertTrue(h.expire(6.0))
        assertEquals("missedPower",h.miss)
        h.press(7.0,dial)
        h.press(8.0,dial)
        assertNull(h.press(10.0,dial))
        assertEquals("missedRelease",h.miss)
        h.press(11.0,dial)
        h.press(12.0,dial)
        h.cancel()
        assertNull(h.press(12.4,dial))
        assertEquals(HandStroke.Step.POWER,h.step)
    }

    @Test fun exactLowerBoundAtLongUptime() {
        val h=HandStroke()
        val start=4_000_000.0
        h.press(start,dial)
        val power=start+dial.deadDeg/dial.descent
        h.press(power,dial)
        val hand=assertNotNull(h.press(power+(h.back+1)/dial.sweep,dial))
        assertEquals(30.0,hand.back,1e-7)
        assertEquals(1.0,hand.stop,1e-7)
    }
}
