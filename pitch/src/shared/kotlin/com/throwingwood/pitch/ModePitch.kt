package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONArray
import org.json.JSONObject

/** Wire identifiers are independent of the localized screen captions. */
enum class KubbMode(val id:String,val title:String,val scene:String,val revision:Int,val game:String?=null) {
    KUBB("kubb","Kubb","day",0),
    BASEBALL("baseball","Baseball Kubb","ballpark",4),
    POWER("power","Power Kubb","forge",2),
    SPEED("speed","King Race","speedway",2,"kingrace"),
    MANY("speed","Kubb 99","speedway",2,"many");

    val race get()=game!=null
    val variant get()=id.takeUnless {this==KUBB}
    val label get()=if(this==POWER)"Power Kubb" else title

    private fun options(data:JSONObject):Boolean {
        if(!data.isNull("variantRev") && data.opt("variantRev")!=revision)return false
        if(!data.isNull("variantRules") && !(this==MANY && data.opt("variantRules")==3))return false
        if(!data.isNull("game") && data.opt("game")!=game)return false
        if(data.isNull("variantOptions"))return true
        val options=data.optJSONObject("variantOptions") ?: return false
        if(options.length()==0)return true
        val n=options.opt("innings")
        return when(this) {
            BASEBALL -> options.length()==1 && n is Int && n in 6..9
            SPEED -> options.length()==1 && options.opt("game")==game
            MANY -> options.opt("game")==game && options.opt("rules")==3
            else -> false
        }
    }
    fun validRecord(data:JSONObject)=this!=MANY && data.str("variant")==id && data.str("scene")==scene &&
        data.str("mode")=="invite" && !data.optBoolean("quick") &&
        (data.isNull("faded") || data.opt("faded")==false) && options(data)
    fun validDoc(doc:JSONObject)=this!=MANY && doc.str("variant")==id && doc.child("settings").str("scene")==scene &&
        options(doc) && doc.child("computers").length()==0 &&
        listOf("A","B").all {(doc.child("teams").optJSONArray(it)?.length() ?: 0)<=1}
    fun validSetup(setup:JSONObject)=setup.str("variant")==id && setup.str("scene")==scene &&
        setup.opt("variantRev")==revision && (race || setup.opt("togoBlind")==true) && options(setup)
    fun validNeed(state:JSONObject,doc:JSONObject)=state.str("id")==id && state.optInt("rev")==revision &&
        (!race || state.str("game")==game) &&
        (this!=BASEBALL || state.optInt("innings")==doc.child("variantOptions").optInt("innings",6))
    companion object {
        fun of(variant:String,game:String=""):KubbMode?=when {
            variant=="speed" && game=="many" -> MANY
            variant=="speed" && game in listOf("","kingrace") -> SPEED
            game.isNotEmpty() -> null
            else -> entries.firstOrNull {it.id==variant}
        }
    }
}

/** What Send Feedback posts to `report`. A game mode's match names the mode, and which of
 *  its games where it has several; Kubb's names neither (API.md "report"). [language] is the one
 *  the words were in: a wrong translation is looked up by it. */
fun feedback(text:String,where:String,mode:KubbMode,engine:String,client:String,language:String)=obj("r" to
    obj("kind" to "feedback","mode" to where,"text" to text.trim(),"engine" to engine,"client" to client,"language" to language).apply {
        mode.variant?.let {put("variant",it)}
        mode.game?.let {put("game",it)}
    })

/** Link identity is fixed at lookup and kept across socket reconnects and rematches. */
data class ModePitch(val account:String,val mode:KubbMode,val innings:Int=6) {
    init { require(account.isNotBlank() && mode!=KubbMode.MANY && innings in 6..9) }
    companion object {
        const val SIGN_IN="Sign in to play with a friend."
        /** The pitch server could not read who joins. Joining again asks for a new card. */
        const val NO_CARD="We could not see who you are"
        const val UPDATE="This pitch needs a compatible version of the game."
        /** The mode is paused for everybody (`disabled` in `GET /modes`). */
        const val PAUSED="This mode is currently unavailable."
        private const val START_OPTIONS="Update the app to get the newest version, then start: this game has an option yours does not know."
        /** Why the pitch server started nothing, by its code (PROTOCOL.md 4e). As on the web, a racer
         *  who had just gone (`away`) needs no words: the lobby shows who is there. Null for any other code. */
        fun startRefused(code:String)=when(code) {
            "options" -> START_OPTIONS
            "variant" -> PAUSED
            "away" -> ""
            else -> null
        }
        const val PIN="Check the four-digit PIN and join again."
        fun seats(doc:JSONObject,side:String)=doc.child("teams").optJSONArray(side)?.optString(0).orEmpty()
        fun options(innings:Int)=obj("options" to obj("variantOptions" to obj("innings" to innings)))
    }
}
