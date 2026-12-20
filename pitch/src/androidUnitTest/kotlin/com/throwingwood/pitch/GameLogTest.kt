package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Your games' rows, as the web's tests/ui/your-games tests say them. */
class GameLogTest {
    private fun p(name:String?,tag:String?=null,gone:Boolean=false)=JSONObject().put("name",name ?: JSONObject.NULL)
        .apply { if (tag!=null) put("tag",tag); if (gone) put("gone",true) }
    private fun game(kind:String,won:Any?,with:List<JSONObject>,vs:List<JSONObject>,split:Int?=null)=JSONObject()
        .put("kind",kind).put("won",won ?: JSONObject.NULL).put("with",JSONArray(with)).put("vs",JSONArray(vs))
        .apply { if (split!=null) put("split",split) }

    @Test fun aWatchedGameSaysBothSidesAndNoResult() {
        assertEquals("Watched · Ana vs Lukas",GameLog.rowWords(game("watched",null,emptyList(),listOf(p("Ana"),p("Lukas")),1)))
        assertEquals("Watched · Ana, Kai vs Lukas",GameLog.rowWords(game("watched",null,emptyList(),listOf(p("Ana"),p("Kai"),p("Lukas")),2)))
        // no split: half, side A the larger
        assertEquals("Watched · Ana, Kai vs Lukas",GameLog.rowWords(game("watched",null,emptyList(),listOf(p("Ana"),p("Kai"),p("Lukas")))))
        assertEquals("Watched",GameLog.rowWords(game("watched",null,emptyList(),emptyList())))
    }

    @Test fun aPlayedGameSaysItsResultAndWho() {
        assertEquals("Won with Kai · vs Jo, Noor",GameLog.rowWords(game("pitch",true,listOf(p("Kai")),listOf(p("Jo"),p("Noor")))))
        assertEquals("Lost vs Sam",GameLog.rowWords(game("pitch",false,emptyList(),listOf(p("Sam")))))
        assertEquals("Played vs Club Bot",GameLog.rowWords(game("device",null,emptyList(),listOf(p("Club Bot")))))
        // a deleted account by its tag, a nameless one as Guest
        assertEquals("Lost vs #AB12CD34, Guest",GameLog.rowWords(game("pitch",false,emptyList(),listOf(p(null,"#AB12CD34",true),p(null)))))
    }

    @Test fun theRowSaysWhere() {
        assertEquals("Driftwood Cove",GameLog.pitchTitle(JSONObject().put("kind","pitch").put("pitch",JSONObject().put("name","Driftwood Cove"))))
        assertEquals("#QP1",GameLog.pitchTitle(JSONObject().put("kind","watched").put("pitch",JSONObject().put("name",JSONObject.NULL).put("tag","#QP1"))))
        assertEquals("Backyard",GameLog.pitchTitle(JSONObject().put("kind","device").put("pitch",JSONObject.NULL)))
        assertEquals("A pitch",GameLog.pitchTitle(JSONObject().put("kind","pitch")))
    }
}
