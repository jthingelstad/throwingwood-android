package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject

/**
 * Your games' rows (the web's src/ui/your-games.js `rowWords` and `pitchTitle`; words in
 * `contract/words.json` `games`). A watched game (`kind: "watched"`, web 3.2.26 and
 * throwingwood-web#554) is "Watched · Ana vs Lukas", with no win or loss.
 */
object GameLog {
    const val TITLE="Your games"
    const val EMPTY="Games you play or watch show here, with who was in them and where."
    const val WATCHED="Watched"
    const val WON="Won"
    const val LOST="Lost"
    const val PLAYED="Played"
    const val A_PITCH="A pitch"
    const val BACKYARD="Backyard"

    /** A player as a row says them: a deleted account by its tag, a bot or guest by its name. */
    fun personName(p:Any?):String = when(p) {
        is String -> p
        is JSONObject -> (if (p.optBoolean("gone")) text(p,"tag") else text(p,"name")).ifBlank { text(p,"tag") }.ifBlank { "Guest" }
        else -> "Guest"
    }
    private fun text(o:JSONObject,key:String)=if (o.isNull(key)) "" else (o.opt(key) as? String).orEmpty()
    private fun names(a:JSONArray?)=(0 until (a?.length() ?: 0)).map { personName(a!!.opt(it)) }

    /** "Won with Kai · vs Jo, Noor", "Lost vs Sam", "Played vs Sam", "Watched · Ana vs Lukas". */
    fun rowWords(g:JSONObject,label:(String)->String={it}):String {
        if (g.optString("kind")=="watched") {
            val vs=names(g.optJSONArray("vs"))
            // the api's `split` is where side A ends; an answer without it, half
            val split=g.opt("split")
            val half=if (split is Int && split>=0 && split<=vs.size) split else (vs.size+1)/2
            val sides=if (vs.isEmpty()) "" else vs.take(half).joinToString(", ")+" "+label("vs")+" "+vs.drop(half).joinToString(", ")
            return if (sides.isEmpty()) label(WATCHED) else label(WATCHED)+" · "+sides
        }
        val won=g.opt("won")
        val result=label(when (won) { true -> WON; false -> LOST; else -> PLAYED })
        val mates=names(g.optJSONArray("with"))
        val them=names(g.optJSONArray("vs")).joinToString(", ")
        val head=if (mates.isNotEmpty()) "$result ${label("with")} ${mates.joinToString(", ")}" else result
        if (them.isEmpty()) return head
        return if (mates.isNotEmpty()) "$head · ${label("vs")} $them" else "$head ${label("vs")} $them"
    }

    /** The pitch a row is: its name, a Quick Pitch's tag, "Backyard" for a game on a device. */
    fun pitchTitle(g:JSONObject,label:(String)->String={it}):String {
        val p=g.optJSONObject("pitch")
        return p?.let { text(it,"name").ifBlank { text(it,"tag") } }?.ifBlank { null }
            ?: if (p!=null || g.optString("kind")=="pitch") label(A_PITCH) else label(BACKYARD)
    }
}
