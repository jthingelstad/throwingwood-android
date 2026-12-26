package com.throwingwood.desktop

import com.throwingwood.app.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneOffset
import kotlin.test.*

class TaggedGameWordsTest {
    private fun game(winner:String?,teams:JSONObject?=null)=JSONObject()
        .put("n",3).put("at",1_765_152_000_000L)
        .put("result",JSONObject().put("turn",14).put("winner",winner ?: JSONObject.NULL).put("teams",teams ?: JSONObject()).put("computer",JSONObject().put("level","club")))
        .put("players",JSONArray().put(JSONObject().put("side","A").put("name","Ada")).put(JSONObject().put("side","B").put("bot",true).put("name","Club Bot")))
    @Test fun saysWhoWon() {
        val en=Phrases("en")
        assertEquals("Match over",TaggedGameWords.result(game(null),en))
        assertEquals("Ada won",TaggedGameWords.result(game("A"),en))
        assertEquals("The Oaks won",TaggedGameWords.result(game("A",JSONObject().put("A","The Oaks")),en))
        assertEquals("Club Bot won",TaggedGameWords.result(game("B"),en))
        assertEquals(Phrases("sv").bot("club")+" vann",TaggedGameWords.result(game("B"),Phrases("sv")))
    }
    @Test fun saysWhichGameAndEachSide() {
        val en=Phrases("en")
        assertEquals("Game 3 · 14 turns · 8 Dec 2025",TaggedGameWords.line(game("A"),en,ZoneOffset.UTC))
        val g=game("A",JSONObject().put("A","The Oaks").put("B","Club Bot"))
        assertEquals("The Oaks",TaggedGameWords.side(g.getJSONArray("players").getJSONObject(0),g,en))
        assertEquals("Team B",TaggedGameWords.side(g.getJSONArray("players").getJSONObject(1),g,en))
    }
}
