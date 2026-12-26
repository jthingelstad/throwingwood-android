package com.throwingwood.desktop

import org.json.JSONObject
import com.throwingwood.app.*
import com.throwingwood.engine.*
import java.time.*
import kotlin.test.*

/** The words of a row in the Pitches list, against the web's src/net/pitch-list.js. */
class PitchRowWordsTest {
    private val tx=Phrases("en")
    private val now=ZonedDateTime.of(2026,12,25,12,0,0,0,ZoneId.of("UTC"))
    private fun at(days:Long)=now.minusDays(days).toInstant().toEpochMilli()
    private fun line(filter:String="all",vararg parts:Pair<String,Any?>)=PitchRowWords.line(obj(*parts),"Park",tx,filter,now).joinToString(" · ")

    @Test fun aRowSaysWhyItIsHere() {
        assertEquals("Park · no games yet",line("all"))
        assertEquals("Park · 3 games · last game yesterday",line("all","games" to 3,"last" to at(1)))
        assertEquals("Park · last game Monday",line("yours","why" to "yours","last" to at(4)))
        assertEquals("Park · fades in 5 days",line("yours","why" to "yours","mine" to true,"last" to at(25),"fadesAt" to at(-5)))
        assertEquals("Park · fades tomorrow",line("yours","why" to "yours","mine" to true,"fadesAt" to at(-1)))
        assertEquals("Park · House · Beginner",line("all","why" to "house","house" to true,"level" to "beginner"))
        assertEquals("Park · PIN · needs 2 more · Open",line("need","why" to "need","pin" to true,"free" to 2,"mode" to "open"))
        assertEquals("Park · you played here · 2 days ago",line("played","why" to "played","playedAt" to at(2)))
        assertEquals("Park · 1 game · 12 km",line("near","games" to 1,"km" to 12.4))
    }
    @Test fun aWideCardSaysWhatTheLineDoesNot() {
        val p=obj("games" to 3,"players" to 2,"free" to 1,"watchers" to 1,"state" to "match","score" to obj("A" to 3,"B" to 1))
        val line=PitchRowWords.line(p,"Park",tx,now=now)
        assertEquals(listOf("Park","2 playing"),line)
        assertEquals(listOf("1 watching","1 seat free","3 games"),PitchRowWords.facts(p,line,tx,now))
        assertEquals("Live 3–1" to true,PitchRowWords.badge(p,tx))
        assertEquals("Waiting" to false,PitchRowWords.badge(obj("players" to 1,"state" to "lobby"),tx))
        assertNull(PitchRowWords.badge(obj("games" to 3),tx))
    }
    @Test fun theHouseOfferedIsOneRow() {
        val row=JSONObject().put("code","busybusybusy").put("house",true)
        assertEquals("busybusybusy",PitchRowWords.house(JSONObject().put("fallback",row)).single().getString("code"))
        assertTrue(PitchRowWords.house(JSONObject().put("fallback",JSONObject.NULL)).isEmpty())
    }
}
