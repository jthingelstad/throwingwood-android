package com.throwingwood.app

import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MatchTest {
    @Test fun planner() {
        val arc = PlanControl(obj("min" to 0,"max" to 165,"knee" to 15,"tick" to 1,"step" to 5))
        assertEquals(.3, arc.fraction(15.0), 1e-8)
        for (x in 0..165) assertEquals(x.toDouble(),arc.at(arc.fraction(x.toDouble())),1e-8)
        assertTrue(arc.marks(192.0).all { it.at >= .3f })
        val tilt = PlanControl(obj("min" to -20,"max" to 20,"tick" to 1,"step" to 5))
        assertEquals(9,tilt.marks(64.0).size)
        assertEquals(listOf(1,8,32),tilt.marks(400.0).let {m->listOf(m.count {it.long},m.count {!it.long && !it.minor},m.count {it.minor})})
        assertEquals(10.0,tilt.at(.75),1e-8)
    }

    @Test fun endWordsFollowTheFinishingSide() {
        val result = obj("winner" to obj("winner" to "B","turns" to 7), "standing" to obj("B" to 1))
        fun sentence(how:String) = endSentence(result.put("how",how)) { if(it=="A") "You" else "Club Bot" }
        assertEquals("You resigned on turn 7.",sentence("Player 1 resigned"))
        assertEquals("You hit the king too soon on turn 7.",sentence("Player 1 hit the king too soon"))
        assertEquals("You toppled the king with a kubb on turn 7.",sentence("Player 1 toppled the king with a kubb"))
        assertEquals("Club Bot toppled the king on turn 7. You had 1 kubb left.",sentence("Computer toppled the king"))
    }

    @Test fun completeBackyard() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        Engine(app.assets).use { engine ->
            val s = Session(engine)
            s.open(Session.Mode.BACKYARD, Backyard(togo=false).options("Player 1",12))
            for (i in 0..200) {
                if (s.kind=="over") break
                when {
                    s.isCpu || s.busy -> s.skipTurn()
                    s.kind=="raise" -> s.act(obj("type" to "raise"))
                    s.kind=="punish" -> s.act(obj("type" to "punish", "x" to s.cursor!!.num("x"), "y" to s.cursor!!.num("y")))
                    s.ready -> {
                        val dial = s.state.child("dial")
                        val back = (dial.num("powerHi")+dial.num("powerLo"))/2
                        val stop = (dial.num("releaseHi")+dial.num("releaseLo"))/2
                        s.tap(10.0)
                        s.tap(10.0+back/90)
                        s.tap(10.0+back/90+(back+stop)/400)
                        s.skipTurn()
                    }
                    else -> fail(s.kind)
                }
            }
            assertEquals("over",s.kind)
            assertTrue(s.track.optBoolean("done"))
            assertTrue(s.track.str("winner") in listOf("A","B"))
            val hash = engine.call("hash").str("hash")
            val saved = JSONObject(s.track.toString())
            assertEquals(hash,saved.str("hash"))
            s.open(Session.Mode.REPLAY,saved)
            repeat(saved.items("log").size + 2) { s.replayNext(); s.skip() }
            assertTrue(s.replayDone)
            assertEquals(hash,engine.call("hash").str("hash"))
        }
    }
}
