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
    private fun catalog(version:String)=if(version=="4.1.0")EngineCatalog()
        else EngineCatalog("test",::preview)

    @Test fun preview()=run(reference)
    @Test fun staged()=run(companion)

    /** Every ruling of a real game, in the words the notice shows: never the engine's own,
     * which are Kubb's and stay English. */
    @Test fun theNoticeIsInBaseballsWords()=catalog("4.1.0").use { all ->
        val e=all.engine()
        e.call("restore",obj("snap" to companion.str("start"),"strict" to true,"names" to "check"))
        val said=mutableListOf<String?>()
        for(entry in reference.items("log")) {
            e.call("apply",entry.child("a"))
            if(entry.child("a").str("type")!="throw")continue
            val need=e.call("need")
            said+=baseballCall(need.child("variant"),Phrases("es"),Messages("es"))
        }
        assertEquals(listOf<String?>("1 carrera!","1 carrera!","1 carrera!","Strike 1","1 carrera!","1 carrera!"),said)
    }

    @Test fun everyEventHasItsWords() {
        fun call(language:String,vararg events:JSONObject)=
            baseballCall(obj("events" to JSONArray(events.toList())),Phrases(language),Messages(language))
        fun event(kind:String,vararg more:Pair<String,Any?>)=obj("kind" to kind,*more)
        val early=event("early","side" to "A","to" to "B")
        assertEquals("Early king",call("en",event("returned","why" to "base"),early,event("half","why" to "early")))
        assertEquals("Rey antes de tiempo",call("es",early))
        assertEquals("King!",call("en",event("run","count" to 2),event("king","rebound" to true)))
        assertEquals("Run!",call("en",event("run","count" to 1)))
        assertEquals("3 runs!",call("en",event("field","count" to 1),event("run","count" to 3)))
        assertEquals("1 Run!",call("de",event("run","count" to 1)))
        assertEquals("Walk-off!",call("en",event("run","count" to 1),event("half","why" to "walkoff")))
        assertEquals("Strike 2",call("sv",event("returned"),event("strike","n" to 2,"why" to "miss")))
        assertEquals("No run",call("en",event("returned","why" to "order")))
        assertEquals("Demasiado pronto",call("es",event("returned")))
        assertEquals("Hit!",call("en",event("throwoff","round" to 1,"result" to "hit"),event("throwoff","round" to 2)))
        assertEquals("Fehlwurf",call("de",event("throwoff","round" to 1,"result" to "miss")))
        assertNull(call("en",event("field","count" to 2)))
        assertNull(call("en"))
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
            assertEquals(version,e.version)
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
