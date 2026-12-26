package com.throwingwood.renderer

import com.throwingwood.engine.*
import com.throwingwood.input.*
import org.junit.Assert.*
import org.junit.Test

/** v4.0.18 dial and presses from the web's tests/fixtures/baseball-hand.json. */
class HandFrameTest {
    @Test fun androidTouchFrames() {
        val stroke=TimedThrow()
        val dial=obj("deadDeg" to 30,"timing" to obj("back" to 104.02593552449795,"stop" to 40,
            "descent" to 54,"sweep" to 240,"powerLo" to 97.02593552449795,"powerHi" to 111.02593552449795,
            "releaseLo" to 26,"releaseHi" to 54))
        fun press(ms:Int,lag:Int=24,guide:Boolean=false)=stroke.frame(
            touch(if(stroke.phase==TimedThrow.Phase.THROW)Control.THROW else Control.TAP,ms/1000.0).seconds,
            dial,lag/1000.0,guide)
        assertNull(press(1000,0,true))
        assertNull(press(3500,0,true))
        val guide=press(4700,0,true)!!
        assertFalse(guide.has("touch"))
        assertEquals(104.02593552449795,guide.child("hand").num("back"),1e-9)
        assertEquals(40.0,guide.child("hand").num("stop"),1e-9)
        assertNull(press(9000))
        assertNull(press(10948))
        assertNull(press(11028))
        assertEquals("soon",stroke.hand.miss)
        assertNull(press(11527))
        assertEquals(TimedThrow.Phase.THROW,stroke.phase)
        assertNull(press(12000))
        assertNull(press(13948))
        val live=press(14548)!!
        assertEquals(103.896,live.child("hand").num("back"),1e-9)
        assertEquals(40.104,live.child("hand").num("stop"),1e-9)
        assertEquals(2,live.child("hand").length())
        assertFalse(live.has("touch"))
        dial.put("timing",obj("back" to 80.13271968412279,"stop" to 60,"descent" to 54,"sweep" to 240,
            "powerLo" to 73.13271968412279,"powerHi" to 87.13271968412279,"releaseLo" to 43.75,"releaseHi" to 76.25))
        assertNull(press(20000,20))
        assertNull(press(21505,20))
        val opening=press(22089,20)!!
        assertEquals(80.19,opening.child("hand").num("back"),1e-9)
        assertEquals(59.97,opening.child("hand").num("stop"),1e-9)
    }

    @Test fun legacyStillSendsOnlyTouch() {
        val stroke=TimedThrow()
        val dial=obj("releaseLo" to 40,"releaseHi" to 60)
        assertNull(stroke.frame(1.0,dial))
        assertNull(stroke.frame(2.0,dial))
        val frame=stroke.frame(2.35,dial)!!
        assertTrue(frame.has("touch"))
        assertFalse(frame.has("hand"))
    }
}
