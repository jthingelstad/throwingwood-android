package com.throwingwood.renderer

import com.throwingwood.engine.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The watcher's camera against numbers the web's own render/freecam.js gives. */
class FreeCamTest {
    private fun lens():JSONObject {
        val c=FreeCam.cameraOf(FreeCam.Orbit(0.0,1.0,1.0,0.0,0.0,0.0),obj("f" to 300,"cx" to 200,"cy" to 130))
        val f=(V(0.0,4.2,.1)-V(9.0,4.0,7.0)).unit()
        for((k,v) in listOf("px" to 9.0,"py" to 4.0,"pz" to 7.0,"lx" to 0.0,"ly" to 4.2,"lz" to .1,
            "fx" to f.x,"fy" to f.y,"fz" to f.z))c.put(k,v)
        return c
    }
    private fun moved()=FreeCam().apply { lens=lens();turn(.7,-.2);zoom(.5);drag(30.0,-12.0) }

    @Test fun theMovesAreTheWebs() {
        val o=moved().orbit!!
        for((want,got) in listOf(.6777814346732809 to o.yaw,.45396353417088603 to o.pitch,5.671199167724583 to o.dist,
            .7585734805765749 to o.x,4.082608471221344 to o.y,.1 to o.z))assertEquals(want,got,1e-9)
        val c=moved().camera(obj())
        for((k,want) in listOf("px" to 4.72880463018015,"py" to 7.278638915039719,"pz" to 2.5869969885192075,
            "fx" to -.7000690739620989,"rx" to -.6270663820917152,"ry" to .7789658223891516,"rz" to 0.0,
            "ux" to -.34160070862376213,"uy" to -.2749880858953227,"uz" to .8987160332849139,
            "f" to 300.0,"cx" to 200.0,"cy" to 130.0))assertEquals(k,want,c.num(k),1e-9)
        assertEquals(.10016742116155979,FreeCam.clamp(o.copy(pitch=0.0,dist=1.0)).pitch,1e-9)
    }

    @Test fun untouchedItIsTheEnginesOwnCameraAndResetGoesBackToIt() {
        val cam=FreeCam().apply { lens=lens() }
        val base=obj("f" to 1)
        assertSame(base,cam.camera(base))
        cam.look(40.0,10.0)
        assertTrue(cam.moved)
        cam.reset(false)
        assertTrue(cam.easing)
        repeat(30) { cam.tick(1/60.0) }
        assertFalse(cam.moved || cam.easing)
        assertSame(base,cam.camera(base))
        cam.look(40.0,10.0);cam.reset(true)
        assertFalse(cam.moved)
    }

    @Test fun theThrowersViewHasNoFreeCamera() {
        val cam=FreeCam()
        cam.look(40.0,10.0);cam.wheel(100.0)
        assertFalse(cam.moved)
    }
}
