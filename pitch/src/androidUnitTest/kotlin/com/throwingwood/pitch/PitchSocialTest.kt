package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PitchSocial against the web's rules (src/ui/emotes.js crowdSide, src/net/emotes.js pickerPages). */
class PitchSocialTest {
    @Test fun practiceAndBackyardNeedNoPitchForTheLocalBubble() {
        val seen=mutableListOf<List<String>>()
        react("new-wave",null) { id,role,member->seen+=listOf(id,role,member) }
        assertEquals(listOf(listOf("new-wave","you","")),seen)
    }
    @Test fun aNewBadgeUsesOnlyItsOwnServedIcon() {
        val defs=JSONObject("""{"badges":[{"id":"firstWin","levels":{"one":1},"icon":"/art/badges/firstWin-{level}-{size}.png"}]}""")
        assertEquals("art/badges/firstWin-one-256.png",Catalogs.icon(defs,"firstWin","one"))
        assertEquals(null,Catalogs.icon(defs,"firstWin","club"))
        defs.getJSONArray("badges").getJSONObject(0).put("icon","https://example.invalid/one.png")
        assertEquals(null,Catalogs.icon(defs,"firstWin","one"))
    }
    @Test fun aWatchersSideIsTheWebs() {
        // worked out with the web's crowdSide
        val web=mapOf("" to "right","a" to "left","b" to "right","member-1" to "right","member-2" to "left",
            "3f2a9c1e-7d4b-4e8a-9b1c-2d3e4f5a6b7c" to "right","ÅÄÖ-💡" to "right")
        for ((id,side) in web) assertEquals(id,side,PitchSocial.crowdSide(id))
    }

    @Test fun eachSeatSaysItsThrow() {
        assertEquals("Easy throw",PitchSocial.throwLine("easy"))
        assertEquals("Hard throw",PitchSocial.throwLine("hard"))
        assertEquals("Standard throw",PitchSocial.throwLine(null))
        assertEquals("Standard throw",PitchSocial.throwLine(""))
    }

    @Test fun aPlaceLeavesOutWhatItLacks() {
        assertEquals("Göteborg, Sweden",PitchSocial.place("Göteborg","Sweden"))
        assertEquals("Minneapolis, Minnesota, United States",PitchSocial.place("Minneapolis","Minnesota","United States"))
        assertEquals("Sweden",PitchSocial.place("","Sweden"))
        assertEquals("",PitchSocial.place("",""))
    }

    @Test fun onlySomebodyWithoutASeatIsToldToTapOne() {
        assertEquals(LobbyWords.TAP_SEAT,LobbyWords.tapSeat("me",listOf("you")))
        assertEquals(null,LobbyWords.tapSeat("me",listOf("you","me")))
    }

    @Test fun thePickerOpensOnTheQuickEightThenEveryOwnedEmote() {
        val catalog=(1..30).map { "e$it" }
        val quick=listOf("e3","e1","e2","e4","e5","e6","e7","e8")
        val owned=catalog.filter { it!="e20" }.toSet()
        val pages=PitchSocial.pickerPages(catalog,quick,owned)
        assertEquals(quick,pages[0])
        assertEquals((9..16).map { "e$it" },pages[1])
        assertEquals(listOf("e17","e18","e19","e21","e22","e23","e24","e25"),pages[2])
        assertEquals((26..30).map { "e$it" },pages[3])
        assertEquals(4,pages.size)
        // nothing beyond the eight: one page
        assertEquals(1,PitchSocial.pickerPages(catalog,quick,quick.toSet()).size)
    }

    @Test fun theRowShowsConnectedObserversOnly() {
        fun m(id:String,role:String,connected:Boolean=true,name:String="N $id")=JSONObject().put("id",id)
            .put("role",role).put("connected",connected).put("me",JSONObject().put("name",name))
        val list=PitchSocial.watchers(JSONArray(listOf(m("p","player"),m("w1","observer"),
            m("w2","observer",connected=false),m("me","observer"))),"me")
        assertEquals(listOf("w1","me"),list.map { it.getString("id") })
        assertEquals("N w1",list[0].getString("name"))
        assertEquals(PitchSocial.WATCH_YOU,list[1].getString("name"))
        assertTrue(list[1].getBoolean("you"))
    }

    @Test fun aPitchWithAPinIsPlayedBeforeItIsFollowed() {
        assertEquals(PitchSocial.FOLLOW_PIN to false,PitchSocial.followNote(follows=false,hidden=true))
        assertTrue(PitchSocial.followNote(follows=false,hidden=false).second)
        assertTrue(PitchSocial.followNote(follows=true,hidden=true).second) // it can always be let go
    }
    @Test fun followShowsOnlyOnAnotherPersonsOpenPitch() {
        fun rec(vararg kv:Pair<String,Any?>)=JSONObject().put("code","abc").apply { kv.forEach { (k,v)->put(k,v ?: JSONObject.NULL) } }
        assertTrue(PitchSocial.followShown(true,rec(),"abc"))
        assertTrue(PitchSocial.followShown(true,rec("faded" to null),"abc"))
        assertFalse(PitchSocial.followShown(false,rec(),"abc"))
        assertFalse(PitchSocial.followShown(true,null,"abc"))
        assertFalse(PitchSocial.followShown(true,rec(),"xyz"))
        assertFalse(PitchSocial.followShown(true,rec("mine" to true),"abc"))
        assertTrue(PitchSocial.followAtEnd(true,rec("mine" to true),"abc"))
        assertFalse(PitchSocial.followAtEnd(true,rec("quick" to true),"abc"))
        assertFalse(PitchSocial.followShown(true,rec("quick" to true),"abc"))
        assertFalse(PitchSocial.followShown(true,rec("house" to true),"abc"))
        assertFalse(PitchSocial.followShown(true,rec("faded" to 1766000000000L),"abc"))
    }

    /** The api's refusals of a follow (API.md "Watch a pitch"), and the card's own pitch and Quick Pitch. */
    @Test fun aRefusedFollowSaysWhy() {
        assertEquals("This pitch has a PIN. Play here first, then follow it.",PitchSocial.followRefused("pin"))
        assertEquals("The host took you off this pitch, so you can't follow it.",PitchSocial.followRefused("taken-off"))
        assertEquals(PitchSocial.FOLLOW_TOO_MANY,PitchSocial.followRefused("too-many"))
        for(other in listOf(null,"","no-pitch"))assertEquals(PitchSocial.FOLLOW_FAILED,PitchSocial.followRefused(other))
        fun shown(json:String,signed:Boolean=true)=PitchSocial.cardFollowShown(signed,JSONObject(json))
        assertTrue(shown("{}"));assertTrue(shown("""{"faded":null}"""));assertTrue(shown("""{"faded":false}"""))
        assertFalse(shown("{}",false))
        for(no in listOf("""{"mine":true}""","""{"quick":true}""","""{"faded":1766000000000}"""))assertFalse(no,shown(no))
    }
}
