package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The web's tests/net/aim.test.mjs. */
class AimTest {
    private fun aim(seq:Int,x:Double,arm:Double=0.0,phase:String="winding",back:Double=0.0)=
        obj("seq" to seq,"x" to x,"y" to 0,"arm" to arm,"phase" to phase,"back" to back)
    private fun AimBuffer.cast(from:String,ts:Double,s:JSONObject,k:Int,arrival:Double)=
        push(from,obj("t" to "aim","s" to s,"k" to k,"c" to ts),ts,arrival)

    @Test fun `at most 15 a second, only what changed, and the release always`() {
        val out=AimSender()
        val sent=(0..1000 step 10).mapNotNull {out.sample(aim(1,it.toDouble()),it.toDouble())}
        assertTrue("${sent.size} sent",sent.size in 14..16)
        assertEquals(sent.indices.map {it+1},sent.map {it.getInt("k")})
        assertEquals("aim",sent[0].getString("t"))
        assertNotNull(out.sample(aim(1,1000.5),1500.0))
        assertNull(out.sample(aim(1,1000.5),2000.0))
        assertNotNull(out.sample(aim(1,1000.5),2001.0,force=true))
        out.reset()
        assertNotNull(out.sample(aim(1,1000.5),2100.0))
        assertNull(out.sample(null,9000.0))
    }
    @Test fun `straight lines between samples, the arm the short way, the rest the earlier's`() {
        val a=aim(1,0.0,350.0,"winding",0.0)
        val b=aim(1,10.0,10.0,"swinging",1.0)
        val m=lerpAim(a,b,.5)
        assertEquals(5.0,m.getDouble("x"),1e-9)
        assertEquals(.5,m.getDouble("back"),1e-9)
        assertEquals(0.0,m.getDouble("arm"),1e-9)
        assertEquals("winding",m.getString("phase"))
        assertSame(a,lerpAim(a,b,0.0))
        assertSame(b,lerpAim(a,b,1.0))
        assertEquals(0.0,lerpAim(aim(1,0.0,0.0),aim(1,0.0,180.0),.5).getDouble("arm"),1e-9)
    }
    @Test fun `an aim no engine could draw is not taken in`() {
        val buf=AimBuffer()
        fun bad(change:(JSONObject)->Unit)=assertFalse(buf.cast("m1",1000.0,aim(1,1.0).also(change),1,1030.0))
        bad {it.put("x","bad")}
        bad {it.remove("y")}
        bad {it.put("x",1e9)}
        for(k in listOf("tx","ty","release","tilt","spin","mix","arm","back","seq"))bad {it.put(k,"1")}
        bad {it.put("phase",3)}
        bad {it.put("on",obj("id" to "a1"))}
        assertNull(buf.offset)
        assertNull(buf.at(1e12))
        assertTrue(buf.cast("m1",1000.0,aim(1,1.0).put("on",JSONObject.NULL).put("tx",JSONObject.NULL),1,1030.0))
    }
    @Test fun `drawn 100 ms behind the newest the network could bring`() {
        val buf=AimBuffer()
        // the device's clock is 5000 ms ahead of the server's; the network takes 30 to 60 ms
        listOf(30,60,35,50,45,30).forEachIndexed {i,late->
            val ts=1000.0+i*66
            assertTrue(buf.cast("m1",ts,aim(1,i*10.0),i+1,ts+5000+late))
        }
        assertEquals(5030.0,buf.offset!!,0.0)
        assertEquals(25.0,buf.at(1000+2*66+33+5030+100.0)!!.getDouble("x"),1e-9)
        assertEquals(0.0,buf.at(0.0)!!.getDouble("x"),0.0)
        assertEquals(50.0,buf.at(1e12)!!.getDouble("x"),0.0)
        assertTrue(buf.moving(6400.0))
        assertFalse(buf.moving(1e12))
    }
    @Test fun `never between two throws or two senders`() {
        val buf=AimBuffer(0.0)
        buf.cast("m1",1000.0,aim(1,0.0),1,1000.0)
        buf.cast("m1",1100.0,aim(2,100.0),2,1100.0)
        assertEquals(0.0,buf.at(1050.0)!!.getDouble("x"),0.0)
        buf.cast("m2",1200.0,aim(2,500.0),1,1200.0)
        assertEquals(100.0,buf.at(1150.0)!!.getDouble("x"),0.0)
        assertFalse(buf.cast("m2",1150.0,aim(2,9.0),1,1250.0))
        // the sender opened again: its count starts again, stamped later
        assertTrue(buf.cast("m2",1300.0,aim(2,600.0),1,1300.0))
        assertTrue(buf.cast("m2",1400.0,aim(2,700.0),2,1400.0))
        assertEquals(700.0,buf.at(1400.0)!!.getDouble("x"),0.0)
        assertFalse(buf.push("m2",obj("t" to "shout"),1500.0,1500.0))
    }
    @Test fun `an action waits for the aim before it, at most 250 ms`() {
        val buf=AimBuffer()
        assertEquals(0.0,buf.holdFor(1000.0,1000.0),0.0)
        buf.cast("m1",1000.0,aim(1,0.0),1,1040.0)
        assertEquals(1010+40+100-1050.0,buf.holdFor(1010.0,1050.0),1e-9)
        assertEquals(0.0,buf.holdFor(1010.0,2000.0),0.0)
        assertEquals(0.0,buf.holdFor(11000.0,11040.0),0.0)
        assertEquals(0.0,buf.holdFor(null,1050.0),0.0)
        val slow=AimBuffer(1000.0)
        slow.cast("m1",1000.0,aim(1,0.0),1,1000.0)
        assertEquals(250.0,slow.holdFor(1000.0,1000.0),0.0)
    }
}
