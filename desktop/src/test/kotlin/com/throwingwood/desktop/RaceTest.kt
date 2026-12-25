package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.renderer.*
import com.throwingwood.pitch.KubbMode
import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.*

/** What Speed Kubb says of a race, read from the engine's view: the web's modes/speed words. */
class RaceTest {
    private fun words(language:String="en")=RaceWords(Phrases(language)) {if(it=="A")"You" else "Computer"}
    private fun lane(vararg of:Pair<String,Any?>)=obj("left" to 5,"batons" to 0,"cracks" to 0,"cpu" to true,*of)
    private fun king(a:JSONObject,b:JSONObject,vararg of:Pair<String,Any?>)=obj("kubbs" to 5,"phase" to "race","lanes" to obj("A" to a,"B" to b),*of)
    private fun many(a:JSONObject,b:JSONObject,attacks:List<JSONObject> = emptyList())=obj("phase" to "race","many" to
        obj("cracksOut" to 3,"fieldMax" to 5,"landMax" to 2,"pressure" to 1,"attacks" to JSONArray(attacks)),
        "lanes" to obj("A" to a,"B" to b,"C" to lane("name" to "Club Bot 2")))
    private fun kubbs(n:Int)=JSONArray(List(n) {obj("id" to "k$it","from" to "B","at" to 0,"x" to it-2.0,"y" to 6.0)})

    @Test fun theClockReadsAsTheWebs() {
        val w=words()
        assertEquals("2.4",w.clock(2_430))
        assertEquals("1:05.0",w.clock(65_040))
        assertEquals("31.90",w.finish(31_900))
    }
    @Test fun theGapIsInKubbsOrInTime() {
        val w=words()
        val ahead=lane("left" to 3,"splits" to JSONArray(listOf(4_000,9_000)))
        val behind=lane("left" to 4,"splits" to JSONArray(listOf(5_500)))
        assertEquals("1 kubb ahead",w.standing(ahead,behind,5).words)
        assertEquals("1 kubb behind",w.standing(behind,ahead,5).words)
    }
    @Test fun aFieldTakesFiveAndTheNextCracksIt() {
        val waiting=JSONArray(listOf(obj("n" to 2,"from" to "B","at" to 1_000)))
        val room=Races.next(many(lane(),lane()),lane("field" to kubbs(3),"waiting" to waiting),2_000)
        assertEquals(2,room.lands);assertFalse(room.crack)
        val full=Races.next(many(lane(),lane()),lane("field" to kubbs(4),"waiting" to waiting),2_000)
        assertTrue(full.crack)
        // before it is due it is in the air
        assertEquals(2,Races.next(many(lane(),lane()),lane("waiting" to waiting),500).air)
    }
    @Test fun oneWithACrackLeftIsInDanger() {
        val v=many(lane("cracks" to 2),lane())
        assertEquals(1,Races.danger(v,"A",0))
        assertEquals(0,Races.danger(v,"B",0))
    }
    @Test fun aRivalStaysBesideYouWhileItIsIn() {
        val v=many(lane(),lane())
        assertEquals(listOf("C","B"),Races.beside(v,"A"))
        v.lane("B").put("out","cracks")
        assertEquals("C",Races.beside(v,"A",listOf("C","B"))[0])
    }
    @Test fun tilesPutTheOneInTroubleFirst() {
        val v=many(lane(),lane())
        v.lane("C").put("cracks",2)
        assertEquals(listOf("C","B"),Races.byTrouble(v,"A"))
        v.lane("C").put("out","cracks")
        assertEquals(listOf("B","C"),Races.byTrouble(v,"A"))
    }
    @Test fun aLaneIsKnownByItsNumberOrInitials() {
        assertEquals("4",Races.tag(lane("name" to "Club Bot 4"),"D"))
        assertEquals("1",Races.tag(lane("name" to "Club Bot"),"D"))
        assertEquals("KT",Races.tag(obj("name" to "King Thing"),"D"))
    }
    @Test fun aSentKubbWearsItsSendersColour() {
        val board=RaceBoard {_,_->obj()}
        val v=many(lane("field" to kubbs(1)),lane())
        board.frame(v,obj("lanes" to obj()),"A",5_000,true)
        val shown=board.pieces(listOf(obj("id" to "k0","kind" to "kubb","team" to "A","x" to -2.0,"y" to 6.0,"z" to .075),obj("id" to "a1","kind" to "kubb","x" to 0.0,"y" to 0.0)))
        assertEquals(0x3b82f6,shown[0].optInt("fill"))
        assertFalse(shown[1].has("fill"))
        assertEquals("1",board.sent.single().tag)
    }
    @Test fun twoOfOneNameAreToldApart() {
        val names=listOf("Lucky Larch","Kind Kapok","Lucky Larch","Lucky Larch")
        assertEquals(listOf("Lucky Larch","Kind Kapok","Lucky Larch II","Lucky Larch III"),apart(names))
        assertEquals(apart(names),apart(apart(names)))
        assertEquals(listOf("",""),apart(listOf("","")))
        val v=many(lane("cpu" to false,"name" to "Lucky Larch"),lane("cpu" to false,"name" to "Lucky Larch"))
        repeat(2) {Races.tellApart(v)}
        assertEquals("Lucky Larch II",v.lane("B").str("name"))
        assertEquals("L2",Races.tag(v.lane("B"),"B"))
        assertEquals("Club Bot 2",v.lane("C").str("name"))
    }
    /** What somebody sees who has no lane to throw in: people before computers, whoever is here before whoever is away. */
    @Test fun aWatcherIsShownWhereSomethingHappens() {
        fun person(vararg of:Pair<String,Any?>)=lane("cpu" to false,*of)
        fun next(v:JSONObject,change:(JSONObject)->Unit)=JSONObject(v.toString()).also(change)
        var v=many(person(),person())
        val here={_:String->false}
        val watch=RaceWatch()
        assertEquals("A",watch.at(v,0,0,here))
        // a crack is worth going to, but not before the lane has been seen a while
        v=next(v) {it.lane("B").put("cracks",1)}
        assertEquals("A",watch.at(v,1000,1000,here))
        v=next(v) {it.lane("B").put("cracks",2)}
        assertEquals("B",watch.at(v,4500,4500,here))
        // out: seen a little longer, then on to the person still in, never a computer
        v=next(v) {it.lane("B").put("out","cracks")}
        assertEquals("B",watch.at(v,9000,9000,here))
        assertEquals("A",watch.at(v,9000+RaceWatch.GONE,9000+RaceWatch.GONE,here))
        // the last person away: a computer who is throwing
        assertEquals(listOf("C"),RaceWatch.from(v) {it=="A"})
        assertEquals(listOf("A"),RaceWatch.from(v,here))
        // with nothing anywhere, the next one round
        val quiet=many(person(),person())
        val round=RaceWatch("A",0)
        assertEquals("A",round.at(quiet,0,RaceWatch.MOST-1,here))
        assertEquals("B",round.at(quiet,0,RaceWatch.MOST,here))
    }
    @Test fun aWatcherHasNoPlaceAtTheEnd() {
        val v=many(lane(),lane("cpu" to false,"name" to "Kind Kapok")).put("phase","over").put("how","last")
        assertEquals("Kind Kapok wins",words().manyHead(v,"","B").title)
        assertEquals("Dead heat",words().manyHead(v,"","").title)
    }
    /** While a race counts to GO the aim and the arc may be set, as on the web, and nothing is thrown. */
    @Test fun theAimIsSetBeforeGo()=EngineCatalog().use {release->
        for(mode in listOf(KubbMode.SPEED,KubbMode.MANY)) {
            val engine=release.engine("4.1")
            val s=Session(engine)
            s.open(Session.Mode.BACKYARD,modeOptions(engine,mode,"Player","easy","club"))
            s.tick(.016)
            assertEquals("countdown",s.variant.str("phase"))
            assertTrue(s.ready)
            fun at()=s.state.child("aim").child("marker").num("x")
            val from=at()
            s.aim("nudgeTarget",obj("dx" to .3,"dy" to 0.0))
            val set=at()
            assertNotEquals(from,set)
            s.tap(0.0);s.tap(1.0);s.tap(2.0)
            assertEquals(TimedThrow.Phase.THROW,s.stroke.phase)
            assertEquals(0,s.laneState.optInt("batons"))
            // an open plate does not disturb the count
            s.planning=true
            repeat(200) {s.tick(.02)}
            s.planning=false
            assertEquals("race",s.variant.str("phase"))
            assertTrue(s.ready)
            assertEquals(set,at(),1e-9)
            s.tap(10.0)
            assertNotEquals(TimedThrow.Phase.THROW,s.stroke.phase)
            // thrown: the hand is still the racer's while the baton is down the lane, and no menu takes the keys
            assertFalse(s.between)
            s.tap(11.4);s.tap(11.9)
            var clock=11.9
            while(s.ready && clock<16) {clock+=.02;s.tick(.02)}
            assertFalse(s.ready)
            assertTrue(s.between)
        }
    }
}
