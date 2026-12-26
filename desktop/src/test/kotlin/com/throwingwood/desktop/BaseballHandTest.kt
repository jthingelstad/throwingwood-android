package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.TimedThrow
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.*

/** Replay both web releases against real Lua, including the physical press sequence,
 * the CPU's own swing and a new Lua state reading the saved match. */
class BaseballHandTest {
    private fun bytes(name:String)=checkNotNull(javaClass.getResource("/$name")).readBytes()
    private val original=bytes("baseball-hand.json")
    private val reference=JSONObject(original.decodeToString())
    private val companion=JSONObject(bytes("baseball-hand-4.1.json").decodeToString())
    private val release=engineResources("Engine")
    private fun preview(path:String)=javaClass.getResource("/reference-engine/$path")?.readBytes() ?: release(path)
    private fun catalog(version:String)=if(version==companion.str("engine"))EngineCatalog()
        else EngineCatalog("test",::preview)

    @Test fun preview()=run(reference)
    @Test fun staged()=run(companion)

    /** What the throws of a real game meant, as it is said over the pitch. */
    @Test fun theResultIsInBaseballsWords()=catalog(companion.str("engine")).use { all ->
        val e=all.engine()
        e.call("restore",obj("snap" to companion.str("start"),"strict" to true,"names" to "check"))
        val said=mutableListOf<String>()
        for(entry in reference.items("log")) {
            e.call("apply",entry.child("a"))
            if(entry.child("a").str("type")!="throw")continue
            val need=e.call("need")
            said+=said("es",need.child("variant")).joinToString(" ") {it.word}
        }
        assertEquals(listOf("1 carrera!","1 carrera!","1 carrera!","Strike 1","1 carrera!","1 carrera!"),said)
    }

    /** What is said over the pitch for a throw's events, one after another. */
    private fun said(language:String,view:JSONObject)=BaseballWords(Phrases(language),Messages(language)) {if(it=="A")"Ada" else "Bo"}.let {w->
        view.items("events").mapNotNull {w.flash(it,view)}
    }
    @Test fun everyEventHasItsWords() {
        fun call(language:String,vararg events:JSONObject)=
            said(language,obj("away" to "A","events" to JSONArray(events.toList()))).map {it.word}
        fun event(kind:String,vararg more:Pair<String,Any?>)=obj("kind" to kind,*more)
        val early=event("early","side" to "A","to" to "B")
        assertEquals(listOf("Early king"),call("en",early,event("half","why" to "early")))
        assertEquals(listOf("Rey antes de tiempo"),call("es",early))
        assertEquals(listOf("2 runs!","King!"),call("en",event("run","side" to "A","count" to 2),event("king","rebound" to true)))
        assertEquals(listOf("Run!"),call("en",event("run","side" to "A","count" to 1)))
        assertEquals(listOf("3 runs!"),call("en",event("field","count" to 1),event("run","side" to "A","count" to 3)))
        assertEquals(listOf("1 Run!"),call("de",event("run","side" to "A","count" to 1)))
        assertEquals(listOf("Run!","Walk-off!"),call("en",event("run","side" to "A","count" to 1),event("half","side" to "A","why" to "walkoff")))
        // with a strike, the strike says why the base stands again
        assertEquals(listOf("Strike 2"),call("sv",event("returned"),event("strike","n" to 2,"why" to "miss")))
        assertEquals(listOf("No run"),call("en",event("returned","why" to "order")))
        assertEquals(listOf("Demasiado pronto"),call("es",event("returned")))
        assertEquals(listOf("Hit!","Round 2"),call("en",event("throwoff","side" to "A","round" to 1,"result" to "hit"),event("throwoff","round" to 2)))
        assertEquals(emptyList(),call("en",event("field","count" to 2)))
        assertEquals(emptyList(),call("en"))
    }
    @Test fun theLineTheCardAndTheFinalSayWhatTheWebSays() {
        val w=BaseballWords(Phrases("en"),Messages("en")) {if(it=="A")"Ada" else "Bo"}
        fun line(a:Int,b:Int,ka:Int=0,kb:Int=0)=obj("A" to obj("R" to a,"K" to ka),"B" to obj("R" to b,"K" to kb))
        val play=obj("phase" to "play","away" to "A","half" to "bottom","inning" to 4,"innings" to 6,"strikes" to 0)
        assertEquals("The lag · closest to the king wins it",w.status(obj("phase" to "lag","away" to "A"),null))
        assertEquals("Bottom 4th · Bo at bat",w.status(play,obj("kind" to "throw","setup" to obj("projectile" to "baton"))))
        assertEquals("Bottom 4th · Bo inkasts, 2 of 3",w.status(play,obj("kind" to "throw","setup" to obj("kind" to "toss","n" to 2,"of" to 3))))
        assertEquals("Bottom 4th · Ada raises",w.status(play,obj("kind" to "raise","side" to "A")))
        assertEquals("Bottom 4th · Bo, one strike to go",w.status(JSONObject(play.toString()).put("strikes",2),null))
        // the top of the 5th is on: Bo's half, the bottom of the 4th, is over
        val half=obj("kind" to "half","side" to "B","runs" to 2,"why" to "strikes")
        val next=JSONObject(play.toString()).put("half","top").put("inning",5).put("events",JSONArray(listOf(half)))
        val card=assertNotNull(w.between(half,next,obj("setup" to obj("kind" to "toss","of" to 3))))
        assertEquals("Three strikes",card.eyebrow)
        assertEquals("End of the 4th",card.title)
        assertEquals("Top of the 5th",card.go)
        assertEquals(listOf("Two runs for Bo this half.","Ada inkasts three kubbs, then bats."),card.rows.map {it.text})
        val over=obj("phase" to "over","away" to "A","half" to "bottom","inning" to 6,"innings" to 6,"line" to line(4,4,1,2),"how" to "kings")
        w.finish(over,"B","B").let {
            assertEquals("You win on kings",it.title)
            assertEquals("Tied 4 to 4 after six. Two kings to one settles it.",it.line)
        }
        w.finish(JSONObject(over.toString()).put("line",line(7,3)).put("how","runs"),"A","B").let {
            assertEquals("Ada wins 7 to 3",it.title)
            assertEquals("Six full innings.",it.line)
        }
    }

    private fun run(game:JSONObject) {
        val sha=MessageDigest.getInstance("SHA-256").digest(original).joinToString(""){"%02x".format(it)}
        assertEquals(companion.str("referenceSha256"),sha)
        val version=game.str("engine")
        val log=reference.items("log")
        val expected=log.mapIndexed { i,entry->game.optJSONArray("hashes")?.getString(i) ?: entry.str("h") }
        val save=game.child("save")
        val strokes=reference.items("strokes").associateBy {it.str("id")}
        val at=reference.child("setup").child("start")
        var index=0
        fun hash(e:Engine)=e.call("hash").str("hash")
        fun record(e:Engine,action:JSONObject) {
            assertEquals(log[index].child("a").str("type"),action.str("type"))
            assertEquals(expected[index],hash(e),"after action $index")
            index++
        }
        fun bot(e:Engine) {
            assertTrue(e.call("need").optBoolean("cpu"))
            repeat(300) {
                val frame=e.call("frame",obj("dt" to 1.0/60,"speed" to 8,"at" to at))
                val action=frame.optJSONObject("action") ?: return@repeat
                assertTrue(action.optBoolean("scripted") && action.has("swing"))
                record(e,action)
                e.call("finish")
                return
            }
            fail("bot did not play")
        }
        fun press(e:Engine,id:String):JSONObject? {
            val stroke=strokes.getValue(id)
            val dial=e.call("view").child("dial")
            val timing=dial.getJSONObject("timing")
            for(k in stroke.child("timing").keySet())
                assertEquals(stroke.child("timing").getDouble(k),timing.getDouble(k),1e-9,k)
            val input=TimedThrow().apply {level="easy"}
            val presses=stroke.getJSONArray("pressesMs")
            val raw=(0..2).map {n->
                input.frame(presses.getDouble(n)/1000,dial,stroke.getDouble("lagMs")/1000,stroke.getBoolean("guided"))
            }
            assertNull(raw[0]);assertNull(raw[1])
            if(stroke.isNull("hand")) {
                assertNull(raw[2]);assertNotNull(input.hand.miss)
                return null
            }
            val args=assertNotNull(raw[2])
            for(k in listOf("back","stop"))
                assertEquals(stroke.child("hand").getDouble(k),args.child("hand").getDouble(k),1e-9)
            val frame=e.call("frame",args.put("dt",1.0/60).put("at",at))
            assertEquals("release",frame.str("event"))
            if(id!="opening")assertEquals(1,frame.child("recording").child("result").getInt("down"))
            e.call("finish")
            return frame.getJSONObject("action")
        }
        catalog(version).use { all ->
            val e=all.engine()
            // a patch after the recording throws the same
            assertEquals(version.substringBeforeLast("."),e.version.substringBeforeLast("."))
            e.call("new",reference.child("practice"))
            press(e,"guided")
            val reset=e.call("new",reference.child("practice"))
            assertEquals(4.25,reset.child("aim").child("marker").getDouble("y"))
            assertFalse(reset.items("items").first().getBoolean("toppled"))
            assertNull(press(e,"early"));press(e,"repeat")
            e.call("new",reference.child("setup"))
            assertEquals(game.str("h0"),hash(e))
            record(e,assertNotNull(press(e,"opening")))
            assertEquals("variant",e.call("need").str("kind"))
            val choice=log[index].child("a")
            e.call("apply",choice);record(e,choice)
            bot(e)
            assertEquals(save.getInt("after"),index)
            assertEquals(save.str("hash"),hash(e))
        }
        catalog(version).use { all ->
            val e=all.engine()
            e.call("restore",obj("snap" to save.str("snap"),"strict" to true,"names" to "check"))
            assertEquals(save.str("hash"),hash(e))
            while(e.call("need").optBoolean("cpu") && index<log.lastIndex)bot(e)
            assertEquals("A",e.call("need").str("side"))
            val resign=log[index].child("a")
            e.call("apply",resign);record(e,resign)
            assertEquals(log.size,index)
            val line=e.call("need").child("variant").child("line")
            assertEquals(0,line.child("A").getInt("R"))
            assertEquals(5,line.child("B").getInt("R"))
            // All nine original web actions also have to verify without remeasuring the inputs.
            e.call("restore",obj("snap" to game.str("start"),"strict" to true,"names" to "check"))
            index=0
            for(entry in log) {
                val action=entry.child("a")
                e.call("apply",action);record(e,action)
            }
        }
    }
}
