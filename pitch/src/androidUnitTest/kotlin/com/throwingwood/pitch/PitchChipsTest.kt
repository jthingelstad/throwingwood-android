package com.throwingwood.pitch

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A pitch match's chips row (PitchChips), as the web's tests/net/pitch-chips.test.mjs. */
class PitchChipsTest {
    @Test fun exactResultWaitsForVerificationAndStopsOnAChangedCard() = runBlocking {
        val paid=JSONObject().put("status","paid").put("amount",4).put("balance",6)
        val pending=JSONObject().put("status","pending")
        var asks=0
        suspend fun ask(f:()->JSONObject)=PitchChips.payment({ asks++; f() },"abc",2,
            waits=listOf(0L,0L,0L),exact=true)
        assertEquals(4,ask { if (asks==1) pending else paid }!!.first.getInt("amount"))
        assertEquals(2,asks)
        assertNull(ask { JSONObject().put("status","unpaid") })
        assertEquals(3,asks)
        var current=true
        assertNull(PitchChips.payment({ current=false; paid },"abc",2,{current},listOf(0L),exact=true))
        val card=MatchEnd()
        val room=Any()
        val before=card.begin(room,1,"self",42L)!!
        card.begin(room,1,"self",43L)
        assertEquals(false,before())
    }

    @Test fun installedTwiceRematchAndAccountChange() {
        val card=MatchEnd()
        val room=Any()
        val first=card.begin(room,1,"A")!!
        assertNull(card.begin(room,1,"A"))
        val next=card.begin(room,2,"A")!!
        assertEquals(false,first())
        val other=card.begin(room,2,"B")!!
        assertEquals(false,next())
        assertEquals(true,other())
        card.clear()
        assertEquals(false,other())
        assertEquals(true,card.begin(room,2,"B")!!())
        assertEquals(false,MatchEnd.showPrize(false,false))
        assertEquals(true,MatchEnd.showPrize(false,true))
    }

    private fun entry(pitch:String?,n:Int?,amount:Int=40,kind:String="match")=JSONObject()
        .put("at",1).put("kind",kind).put("amount",amount).also { e ->
            if (pitch!=null) e.put("pitch",pitch)
            if (n!=null) e.put("n",n)
        }
    private fun answer(vararg recent:JSONObject,balance:Any=1240)=JSONObject()
        .put("balance",balance).put("recent",JSONArray(recent.toList()))

    @Test fun findsThisMatchsPaymentByPitchAndNumber() {
        val paid=PitchChips.paymentFor(answer(entry("abc",2,amount=25),entry("abc",3),entry(null,null,amount=60)),"abc",3)!!
        assertEquals(40,paid.getInt("amount"))
        assertEquals(1240,paid.getInt("balance"))
    }

    @Test fun neverTakesAnotherMatchOrADeviceMatchOrNothingPaid() {
        // the match before, verified late, and a solo match paid at the same moment
        assertNull(PitchChips.paymentFor(answer(entry("abc",2),entry(null,null)),"abc",3))
        assertNull(PitchChips.paymentFor(answer(entry("xyz",3)),"abc",3))
        assertNull(PitchChips.paymentFor(answer(entry("abc",3,amount=0)),"abc",3))
        assertNull(PitchChips.paymentFor(answer(entry("abc",3,kind="badge")),"abc",3))
        assertNull(PitchChips.paymentFor(answer(entry("abc",3),balance=-1),"abc",3))
        assertNull(PitchChips.paymentFor(answer(entry("abc",3),balance="12"),"abc",3))
        assertNull(PitchChips.paymentFor(JSONObject(),"abc",3))
    }

    @Test fun asksAgainUntilTheVerifiedMatchIsPaid() = runBlocking {
        var asked=0
        val found=PitchChips.payment({
            asked++
            when (asked) {
                1 -> answer(entry("abc",2))
                2 -> throw java.io.IOException("offline")
                else -> answer(entry("abc",3,amount=55),entry("abc",2))
            }
        },"abc",3,waits=List(8) { 0L })!!
        assertEquals(3,asked)
        assertEquals(55,found.first.getInt("amount"))
    }

    @Test fun stopsWhenSignedOutOrTheCardMovedOnOrNeverPaid() = runBlocking {
        var asked=0
        assertNull(PitchChips.payment({ asked++; null },"abc",3,waits=List(8) { 0L }))
        assertEquals(1,asked)
        asked=0
        assertNull(PitchChips.payment({ asked++; answer() },"abc",3,still={ asked<2 },waits=List(8) { 0L }))
        assertEquals(2,asked)
        asked=0
        assertNull(PitchChips.payment({ asked++; answer() },"abc",3,waits=List(8) { 0L }))
        assertEquals(8,asked)
    }

    @Test fun theEmoteButtonHidesOverAReplay() {
        assertEquals(true,MatchEnd.showEmotes(true,true,false))
        assertEquals("a replay has no emote button",false,MatchEnd.showEmotes(true,true,true))
        assertEquals("a guest has none",false,MatchEnd.showEmotes(false,true,false))
        assertEquals(false,MatchEnd.showEmotes(true,false,false))
    }
}
