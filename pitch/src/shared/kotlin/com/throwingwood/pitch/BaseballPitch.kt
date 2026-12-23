package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject

/** A Baseball link keeps its identity from API lookup through reconnect and rematch.
 * A Kubb client must never fall back to a Kubb board for a different game. */
data class BaseballPitch(val account:String,val innings:Int=6) {
    init { require(account.isNotBlank() && innings in 6..9) }
    companion object {
        const val MODE="baseball"
        const val SCENE="ballpark"
        const val REV=3
        const val ACCESS="Sign in with an account that has access to Baseball Kubb."
        const val UPDATE="This pitch needs a compatible version of Baseball Kubb."
        fun enabled(account:JSONObject?)=account?.optJSONArray("modes")?.let { a ->
            (0 until a.length()).any { a.opt(it)==MODE }
        }==true
        const val PIN="Check the four-digit PIN and join again."
        fun validOptions(data:JSONObject):Boolean {
            if(!data.isNull("game") || !data.isNull("variantRules"))return false
            if(!data.isNull("variantRev") && data.opt("variantRev")!=REV)return false
            if(data.isNull("variantOptions"))return true
            val options=data.optJSONObject("variantOptions") ?: return false
            if(options.length()==0)return true
            val n=options.opt("innings")
            return options.length()==1 && n is Int && n in 6..9
        }
        fun validRecord(record:JSONObject)=record.str("variant")==MODE && record.str("scene")==SCENE &&
            record.str("mode")=="invite" && !record.optBoolean("quick") &&
            (record.isNull("faded") || record.opt("faded")==false) && validOptions(record)
        fun validDoc(doc:JSONObject)=doc.str("variant")==MODE && doc.child("settings").str("scene")==SCENE &&
            validOptions(doc) && doc.child("computers").length()==0 &&
            listOf("A","B").all {(doc.child("teams").optJSONArray(it)?.length() ?: 0)<=1}
        fun validSetup(setup:JSONObject)=setup.str("variant")==MODE && setup.str("scene")==SCENE &&
            setup.opt("variantRev")==REV && setup.opt("togoBlind")==true && validOptions(setup)
        fun seats(doc:JSONObject,side:String)=doc.child("teams").optJSONArray(side)?.optString(0).orEmpty()
        fun options(innings:Int)=obj("options" to obj("variantOptions" to obj("innings" to innings)))
    }
}
