package com.throwingwood.app

import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.renderer.TimedThrow
import org.junit.Assert.*
import org.junit.Test

class TimingTest {
    @Test fun iPhonePowerFixture() {
        val dial=obj("releaseLo" to 55,"releaseHi" to 65)
        val cases=InstrumentationRegistry.getInstrumentation().context.assets.open("timed-power.csv")
            .bufferedReader().use {it.readLines().drop(1)}
        assertEquals(12,cases.size)
        for(line in cases) {
            val c=line.split(",")
            val stroke=TimedThrow().apply {level=c[1]}
            val t=c[2].toDouble()
            stroke.tap(0.0,dial)
            stroke.tap(t,dial)
            if(c[3]=="swing") {
                assertEquals(c[0],c[4].toDouble(),stroke.armed,1e-10)
                val samples=stroke.tap(t+c[5].toDouble(),dial)
                if(c[6]=="release"){
                    assertEquals(c[0],c[7].toDouble(),stroke.stopAngle,1e-10)
                    assertEquals("up",samples!!.getJSONObject(samples.length()-1).str("phase"))
                } else assertEquals(c[0],if(c[6].endsWith("early"))"soon" else "missedRelease",stroke.miss)
            } else assertEquals(c[0],if(c[3].endsWith("early"))"start" else "missedPower",stroke.miss)
        }
    }
    @Test fun activeEngineAndCooldown() {
        val d=obj("deadDeg" to 30)
        val stroke=TimedThrow()
        stroke.tap(0.0,d);stroke.tap(.25,d)
        assertEquals("start",stroke.miss)
        stroke.tap(.6,d)
        assertEquals(TimedThrow.Phase.THROW,stroke.phase)
        stroke.tap(.75,d)
        assertEquals(TimedThrow.Phase.POWER,stroke.phase)
    }
}
