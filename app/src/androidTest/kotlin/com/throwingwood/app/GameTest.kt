package com.throwingwood.app

import androidx.test.platform.app.InstrumentationRegistry
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import com.throwingwood.renderer.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class GameTest {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext
    private fun Session.throwOnce() {
        check(ready) {kind}
        val d=state.child("dial")
        val power=(d.num("powerHi")+d.num("powerLo"))/2
        tap(10.0)
        tap(10+power/90)
        tap(10+power/90+(power+60)/400)
        repeat(320) {if(busy) tick(.08)}
        assertFalse(busy)
    }
    @Test fun spanishDeviceListAndCompactThrowControls() {
        val locales=android.os.LocaleList.forLanguageTags("it-IT,es-MX,de-DE")
        val language=LanguagePreference.resolve(locales.toLanguageTags().split(','))
        assertEquals("es",language)
        val tx=Phrases(language)
        assertEquals("Español",Messages(language)("language.es"))
        assertEquals("SOLTAR",Messages(language)("timedHand.release"))
        assertEquals("INCL.",tx("TILT"))
        assertEquals("Raso",tx("Drive"))
        assertEquals("4,25",tx.decimal(4.25,2))
        assertEquals("1 DERRIBADO",tx.verdict("1 DOWN"))
    }
    @Test fun stagedHandAndFirstBotAction() {
        fun catalog()=EngineCatalog(app.assets,"test")
        fun Session.settle() {
            repeat(600) {if(!busy)return;tick(.05)}
            fail("throw did not settle")
        }
        val track=catalog().use { engines ->
            val s=Session(engines.engine())
            s.open(Session.Mode.PRACTICE,obj("scene" to "day","lesson" to "field"),"easy",guided=true)
            assertTrue(s.usesHand)
            s.tap(1.0);s.tap(3.5);s.tap(4.7);s.settle()
            assertEquals(true,s.lessonResult)
            s.open(Session.Mode.PRACTICE,obj("scene" to "day","lesson" to "field"),"easy")
            s.tap(12.0);s.tap(13.924);s.tap(14.524);s.settle()
            assertEquals(true,s.lessonResult)
            val setup=baseballOptions("Brave Birch","easy","beginner",6).put("seed",7)
            s.open(Session.Mode.BACKYARD,setup,"easy")
            s.tap(20.0);s.tap(21.485);s.tap(22.069);s.settle()
            assertEquals("variant",s.kind)
            s.act(obj("type" to "variant","act" to "choose","bat" to "last"))
            assertTrue(s.isCpu)
            s.speed=8
            repeat(300) {if(s.track.items("log").size<3)s.tick(1.0/60)}
            assertEquals(3,s.track.items("log").size)
            assertTrue(s.track.items("log").last().child("a").has("swing"))
            JSONObject(s.track.toString())
        }
        catalog().use { engines ->
            val s=Session(engines.engine())
            s.open(Session.Mode.BACKYARD,track,"easy")
            assertEquals(track.str("hash"),s.engine.call("hash").str("hash"))
            assertEquals("ballpark",s.scene)
            assertTrue(s.isCpu)
        }
    }

    @Test fun solo() {
        Engine(app.assets).use {e->
            val s=Session(e)
            for(scene in e.call("scenes").items("scenes")) {
                s.open(Session.Mode.PRACTICE,obj("scene" to scene.str("id")))
                s.aim("setTarget",obj("x" to 1,"y" to 8,"snap" to true))
                s.throwOnce()
                s.aim("setDrill",obj("on" to true))
                s.throwOnce()
            }
            s.open(Session.Mode.BACKYARD,Backyard(togo=false).options("Player 1",12))
            s.throwOnce()
            assertEquals(1,s.track.items("log").size)
            val saved=JSONObject(s.track.toString())
            s.open(Session.Mode.BACKYARD,saved)
            s.throwOnce()
            assertTrue(s.isCpu)
            s.skipTurn()
            assertFalse(s.isCpu)
            repeat(10) {
                if (s.kind=="raise") s.act(obj("type" to "raise"))
                if (s.isCpu) s.skipTurn()
            }
            s.act(obj("type" to "resign","side" to "A"))
            assertEquals("over",s.kind)
            val end=e.call("hash").str("hash")
            s.open(Session.Mode.REPLAY,s.track)
            repeat(1000) {if(!s.replayDone || s.busy) s.tick(.1)}
            assertTrue(s.replayDone)
            assertEquals(end,e.call("hash").str("hash"))
        }
    }
    @Test fun opening() {
        Engine(app.assets).use { e->
            for(b in listOf(Backyard(),Backyard(a=listOf("beginner"),b=listOf("club","pro")))) {
                val s=Session(e)
                s.open(Session.Mode.BACKYARD,b.options("Player 1",23))
                s.throwOnce()
                repeat(500) {if(s.isCpu || s.busy) s.tick(.1)}
                assertEquals("togo",s.track.items("log").first().child("a").str("type"))
                assertTrue(s.ready)
            }
        }
    }
    @Test fun loopback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("loopback")=="yes")
        runBlocking(Dispatchers.Main) {
            val memory=object:Credentials {
                val values=mutableMapOf<String,String?>()
                override fun read(key:String)=values[key]
                override fun put(key:String,value:String?) {values[key]=value}
            }
            val api=Transport(Endpoints.debug,memory,"3.2.0")
            val id=api.send("pitches","POST",obj("quick" to true,"name" to JSONObject.NULL,"scene" to "day")).child("pitch").str("code")
            val e=Engine(app.assets)
            val s=Session(e)
            val r=Pitch(api,e,this,id,false,"Giddy Ginkgo","standard","",true)
            val other=Engine(app.assets)
            val watch=Pitch(api,other,this,id,true,"Player 2","standard","",false)
            var loaded=false
            r.installed={s.open(Session.Mode.ONLINE);loaded=true}
            s.commit=r::act
            s.gate=r::permission
            s.held=r::remember
            suspend fun waitFor(label:String,condition:()->Boolean) {
                repeat(120) { if(condition()) return; delay(50) }
                error("$label: ${r.status} ${r.n} ${r.seq} ${r.mine} ${watch.status} ${watch.n} ${watch.seq}")
            }
            try {
                r.connect()
                waitFor("join"){r.canWrite}
                r.edit("joinTeam",obj("id" to r.you,"side" to "A"))
                waitFor("seat"){r.canWrite}
                r.edit("addComputer",obj("side" to "B","level" to "club","seed" to 1234))
                waitFor("bot"){r.canWrite}
                r.edit("setOptions",obj("options" to obj("togo" to "off")))
                waitFor("options"){r.canWrite}
                r.start(stamp())
                waitFor("start"){loaded}
                assertEquals("A",r.playingSide)
                watch.connect()
                var seen=false
                watch.onMove={_,_->seen=true}
                waitFor("watch"){watch.n==1}
                assertNull(watch.playingSide)
                s.throwOnce()
                waitFor("move"){r.seq>0 && seen}
                assertEquals(e.call("hash").str("hash"),other.call("hash").str("hash"))
            } finally {r.leave();watch.leave();e.close();other.close()}
        }
    }
}
