package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import kotlin.test.*
import org.json.JSONArray
import org.json.JSONObject

/** The card at the start of a turn and the throw for first's verdict, in the web's words. */
class TurnCueTest {
    private val en=Phrases("en")
    private fun throwing(of:Int,kind:String="handoff",setup:JSONObject=obj("projectile" to "baton","kind" to "throw"),pieces:List<JSONObject> = emptyList())=
        obj("kind" to "throw","setup" to setup.put("of",of),"card" to obj("kind" to kind,kind to obj("toName" to "Lucky Larch","pieces" to JSONArray(pieces))))
    private fun field(y:Double,down:Boolean=false)=obj("kind" to "field","y" to y,"down" to down)

    @Test fun `whose turn it is`() {
        assertEquals("Your turn",turnTitle("Lucky Larch",true,en))
        assertEquals("Lucky Larch’s turn",turnTitle("Lucky Larch",false,en))
        assertEquals("Zany Campers’ turn",turnTitle("Zany Campers",false,en))
        assertEquals("Their turn",turnTitle(" ",false,en))
        assertEquals("Am Zug: Lucky Larch",turnTitle("Lucky Larch",false,Phrases("de")))
    }
    @Test fun `what they face`() {
        assertEquals("Two batons. Aim for the base kubbs.",turnLine(throwing(2),en))
        assertEquals("One baton. Go for the king.",turnLine(throwing(1,setup=obj("projectile" to "baton","kingShot" to true)),en))
        // only what stands in the other half is to be cleared
        assertEquals("Six batons. Two field kubbs to clear first.",
            turnLine(throwing(6,pieces=listOf(field(5.0),field(6.0),field(7.0,down=true),field(2.0))),en))
        assertEquals("Throw one kubb into the other half.",turnLine(throwing(1,setup=obj("projectile" to "kubb","kind" to "toss")),en))
        assertEquals("Stand your kubbs up.",turnLine(obj("kind" to "raise"),en))
        assertEquals("Place two punishment kubbs.",turnLine(obj("kind" to "punish","card" to obj("kind" to "settle","settle" to obj("punish" to 2))),en))
    }
    @Test fun `every card in every language`() {
        val needs=listOf(throwing(2),throwing(6,pieces=listOf(field(6.0))),
            obj("kind" to "togo","side" to "B","throwers" to obj("B" to obj("name" to "Lucky Larch"))),
            obj("kind" to "throw","card" to obj("kind" to "pass","pass" to obj("name" to "Lucky Larch","team" to "Zany Campers","from" to 3,"to" to 4))))
        for(l in listOf("sv","de","es","da","fr","nl"))for(n in needs) {
            val here=turnCue(n,false,Phrases(l))!!
            val english=turnCue(n,false,en)!!
            assertNotEquals(english.line,here.line,l)
            assertFalse("{" in here.title+here.line,l)
        }
        val pass=turnCue(needs[3],false,en)!!
        assertEquals("ZANY CAMPERS|Over to Lucky Larch|Lucky Larch throws batons 3 to 4","${pass.kicker}|${pass.title}|${pass.line}")
        assertNull(turnCue(obj("kind" to "throw"),true,en))
    }
    @Test fun `the throw for first says who goes first and how near each came`() {
        val names=mapOf("A" to "Zany Campers","B" to "Tumbling Teak")
        val r=obj("togo" to true,"how" to "closest","first" to "A","A" to obj("mm" to 750),"B" to obj("mm" to 843))
        assertEquals("ZANY CAMPERS GOES FIRST" to "Zany Campers 0.75\u00a0m · Tumbling Teak 0.84\u00a0m",opened(r,en,names::getValue))
        assertEquals("Tumbling Teak hit the king",opened(r.put("B",obj("toppled" to true)),en,names::getValue).second.substringAfter(" · "))
        assertEquals("A TIE: THROW AGAIN",opened(obj("how" to "again","why" to "tie"),en,names::getValue).first)
        assertEquals("THROW AGAIN",opened(obj("how" to "again"),en,names::getValue).first)
        // it is the verdict with nothing else in it, and nobody's own words are in it for a watcher
        val v=assertNotNull(Verdict.from(r,"",null))
        assertSame(r,v.opening)
        assertTrue(v.on.isEmpty() && v.off.isEmpty())
    }
    @Test fun `a punishment kubb is seen in the half it goes in`() {
        assertFalse(placesFar(obj("kind" to "punish","side" to "A","frame" to "A")))
        assertTrue(placesFar(obj("kind" to "punish","side" to "A","frame" to "B")))
        // a watcher, and an engine that names no frame, look over the baseline
        assertFalse(placesFar(obj("kind" to "punish","side" to "A")))
    }
    @Test fun `the advantage line in metres`() {
        assertEquals("ADVANTAGE LINE 3.5 M",advWords("ADVANTAGE LINE  3.5 M",en))
        assertEquals("VORDERLINIE 3,5 M",advWords("ADVANTAGE LINE  3.5 M",Phrases("de")))
        assertEquals("",advWords("",en))
    }
    @Test fun `how it was thrown is said to whoever threw it`() {
        val r=obj("flag" to "MISS","restText" to "50 CM AWAY","verdicts" to obj("power" to "LONG","side" to "STRAIGHT"))
        assertEquals(listOf("LONG"),Verdict.from(r,"")!!.off)
        val theirs=Verdict.from(r,"","A",own=false)!!
        assertEquals("MISS|50 CM AWAY|",theirs.flag+"|"+theirs.rest+"|"+(theirs.on+theirs.off).joinToString())
    }
    @Test fun `each turn's card is said once and goes with the first move`() {
        Engine().use {engine->
            val s=Session(engine)
            s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1).put("cpu","none"))
            val cue=assertNotNull(s.cue)
            assertEquals("handoff",cue.child("card").str("kind"))
            s.dropCue();s.refresh()
            assertNull(s.cue)
            s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",1).put("cpu","none"))
            assertNotNull(s.cue)
            s.aim("setTarget",obj("x" to 1,"y" to 8))
            assertNull(s.cue)
            assertTrue(s.showsAim)
            s.open(Session.Mode.PRACTICE,obj("scene" to "day"))
            assertNull(s.cue)
        }
    }
}
