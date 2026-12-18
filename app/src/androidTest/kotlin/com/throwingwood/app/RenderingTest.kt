package com.throwingwood.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.junit.Assert.*
import org.junit.Test

class RenderingTest {
    @Test fun previewsAreIndependentOfTheMatch() {
        Engine(InstrumentationRegistry.getInstrumentation().targetContext.assets).use { engine->
            val session=Session(engine)
            session.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Brave Birch",12))
            val hash=engine.call("hash").str("hash")
            val view=session.picture.toString()
            val pitch=PitchCanvas(engine)
            val image=Bitmap.createBitmap(340,200,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(image)
            val checks=engine.call("scenes").items("scenes").map {scene->
                image.eraseColor(0)
                pitch.preview(canvas,340f,200f,scene.str("id"),tile=true)
                val pixels=IntArray(340*200)
                image.getPixels(pixels,0,340,0,0,340,200)
                assertTrue(pixels.all {it ushr 24==255})
                assertTrue(pixels.distinct().size>10)
                pixels.contentHashCode()
            }
            assertEquals(9,checks.toSet().size)
            image.recycle()
            assertEquals(hash,engine.call("hash").str("hash"))
            assertEquals(view,session.picture.toString())
        }
    }

    @Test fun reducedMotionFreezesTheWoodsAndArena() {
        Engine(InstrumentationRegistry.getInstrumentation().targetContext.assets).use { engine->
            val pitch=PitchCanvas(engine)
            val image=Bitmap.createBitmap(720,400,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(image)
            val camera=obj("px" to 0,"py" to -6,"pz" to 1.7,"cx" to 200,"cy" to 120,
                "f" to 234,"fy" to 1,"rx" to 1,"uz" to 1)
            val frame=obj("camera" to camera)
            val pixels=IntArray(720*400)
            fun snapshot(scene:String,t:Double,still:Boolean):Int {
                image.eraseColor(0)
                pitch.draw(canvas,frame,scene,"classic",false,1f,false,time=t,reduced=still)
                image.getPixels(pixels,0,720,0,0,720,400)
                return pixels.contentHashCode()
            }
            for(scene in listOf("night","neon")) {
                assertEquals(scene,snapshot(scene,1.0,true),snapshot(scene,1.75,true))
                assertNotEquals(scene,snapshot(scene,1.0,false),snapshot(scene,1.75,false))
            }
            image.recycle()
        }
    }

    @Test fun verdictsUseTheEngineWords() {
        val grades=obj("power" to "ON","release" to "ON TIME","steady" to "SHAKY","side" to "PULLED RIGHT")
        val result=obj("verdicts" to grades,"flag" to "MISS")
        assertEquals(Verdict("MISS",listOf("SHAKY","PULLED RIGHT"),listOf("POWER ON","ON TIME")),
            Verdict.from(result,""))
        val first=obj("togo" to true,"A" to result,"B" to obj("verdicts" to obj("release" to "ON")))
        assertNull(Verdict.from(first,""))
        assertEquals(listOf("POWER ON","ON TIME"),Verdict.from(first,"","A")?.on)
        assertEquals(listOf("ARC ON"),Verdict.from(first,"","B")?.on)
    }

    @Test fun nextPlanClearsTheVerdict() {
        Engine(InstrumentationRegistry.getInstrumentation().targetContext.assets).use { engine->
            val s=Session(engine)
            s.open(Session.Mode.PRACTICE,obj("scene" to "neon"))
            val dial=s.state.child("dial")
            val power=(dial.num("powerHi")+dial.num("powerLo"))/2
            s.tap(10.0);s.tap(10+power/90);s.tap(10+power/90+(power+60)/400)
            repeat(420){if(s.busy)s.tick(.04)}
            assertTrue(s.ready)
            assertNotNull(s.verdict)
            s.setPlan("arc",130.0)
            assertNull(s.verdict)
            assertEquals(45.0,s.state.child("aim").child("plan").num("loft"),.6)
        }
    }
}
