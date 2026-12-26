package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The whole pitch's camera against numbers the web's own game/pitch-view.js gives. */
class PitchViewTest {
    private fun same(c:JSONObject,vararg want:Pair<String,Double>) {
        for((k,v) in want)assertEquals(k,v,c.num(k),1e-6)
    }
    private val side=obj("px" to 2,"py" to -1,"pz" to 1.5,"lx" to 0,"ly" to 5,"lz" to 0,"f" to 900,"cx" to 180,"cy" to 100)

    @Test fun aComputerATabletEitherWayAndASmallWindowFrameItAsTheWebDoes() {
        same(PitchView.fitted(1204.0,900.0),"py" to -6.0,"pz" to 3.7,"f" to 399.0270526815377,"cx" to 200.0,"cy" to 2.0455624110108896)
        same(PitchView.fitted(1180.0,820.0),"py" to -6.25,"pz" to 3.5,"f" to 409.56416464891015,"cy" to 9.92736077481841)
        same(PitchView.fitted(820.0,1180.0),"py" to -5.5,"pz" to 7.2,"f" to 360.5574912891987,"cy" to -105.51637630661999)
        same(PitchView.fitted(600.0,480.0),"py" to -7.75,"pz" to 4.0,"f" to 505.53571428571405,"cy" to -7.428571428571409)
    }

    @Test fun arcAndTiltSwingOutToTheEnginesSideViewAndBack() {
        val v=PitchView().apply { on=true }
        assertFalse(v.easing(false))
        assertTrue(v.easing(true))
        v.tick(.1,true)
        same(v.shown(side,1204.0,900.0),"px" to .3125,"py" to -5.21875,"pz" to 3.35625,"fx" to -.03330443576974507,
            "fy" to .9991330730923519,"rx" to .9994449069791543,"f" to 453.10214358771793,"cx" to 196.875,"cy" to 17.350943284290437)
        repeat(5) { v.tick(.1,true) }
        assertFalse(v.easing(true))
        same(v.shown(side,1204.0,900.0),"px" to 2.0,"f" to 900.0)
        repeat(5) { v.tick(.1,false) }
        assertFalse(v.easing(false))
        same(v.shown(side,1204.0,900.0),"px" to 0.0,"py" to -6.0)
    }

    @Test fun theOtherSidesThrowsTheRaiseAndAPhoneKeepTheEnginesCamera() {
        val v=PitchView()
        assertFalse(v.standsIn(side))
        v.on=true
        assertTrue(v.standsIn(side))
        assertFalse(v.standsIn(obj("kind" to "end")))
        assertFalse(v.standsIn(obj("kind" to "raise")))
    }

    @Test fun aTapComesBackToWhereItLooks() {
        for((w,h) in listOf(1440f to 900f,820f to 1180f)) {
            val rail=if(h>w)0f else 236f
            val cam=Camera(PitchView.fitted((w-rail).toDouble(),h.toDouble()),w,h,rail,anchor=true,whole=true)
            for(p in listOf(V(-2.5,0.0),V(2.5,8.0),V(.4,4.0))) {
                val s=cam.screen(p)
                assertTrue("$p at $s",s.x in 0.0..(w-rail).toDouble() && s.y in 0.0..h.toDouble())
                val back=cam.ground(s.x.toFloat(),s.y.toFloat())!!
                assertEquals(p.x,back.x,1e-3);assertEquals(p.y,back.y,1e-3)
            }
        }
    }
}
