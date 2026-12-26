package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject

/** The side whose end the pitch is seen from: this device's own, but for a mode's kubb it puts
 *  down for a player who left ([mayAct]), whose baseline the camera must stand over (the web's
 *  applySideView). */
fun viewSide(control:JSONObject,need:JSONObject,mayAct:Boolean):String {
    val placing=if(mayAct && need.str("kind")=="variant")need.child("variant").child("place").str("side") else ""
    return listOf(placing,control.optJSONArray("sides")?.optString(0)).firstOrNull {it=="A" || it=="B"} ?: "A"
}

/** PROTOCOL §4e. A claim is a server grant to a single member at a single
 * sequence, not a conclusion the device can draw from the age of a game. */
data class TurnClaim(val n:Int,val seq:Int,val at:Long,val side:String) {
    companion object {
        fun offered(mode:KubbMode,observer:Boolean,mine:String?,n:Int,seq:Int,head:JSONObject):TurnClaim? {
            if(observer || mode !in listOf(KubbMode.BASEBALL,KubbMode.POWER))return null
            if(n<=0 || head.optInt("n")!=n || head.optInt("seq",-1)!=seq || head.optBoolean("over"))return null
            val at=(head.opt("claim") as? Number)?.toLong()?.takeIf {it>0} ?: return null
            val other=when(mine) {"A"->"B";"B"->"A";else->return null}
            return TurnClaim(n,seq,at,other)
        }
    }

    /** Their throw or choice, or the throw for first while they have not thrown (the server gives
     *  a time there only when it waits on them). */
    fun due(serverNow:Long,need:JSONObject)=serverNow>=at && when(need.str("kind")) {
        "togo" -> !need.child("thrown").optBoolean(side)
        "throw","variant" -> need.str("side")==side
        else -> false
    }

    fun canEnd(need:JSONObject,serverNow:Long,snap:String)=due(serverNow,need) &&
        (need.str("kind")=="togo" || JSONObject(snap).child("save").child("game").str("attacker")==side)

    /** Use an isolated engine. A socket refusal or a move that arrives first
     * must never show a win, retire a local match or grant a payment. */
    fun packet(catalog:EngineCatalog,current:Lua,serverNow:Long,client:String):JSONObject? {
        val need=current.call("need")
        if(!due(serverNow,need) || current.minor!=Supported.NEWEST)return null
        val snap=current.call("snapshotWithHash").str("snap")
        if(!canEnd(need,serverNow,snap))return null
        return catalog.alone(Supported.NEWEST).use {copy->
            val engine=copy.engine()
            engine.call("restore",obj("snap" to snap,"strict" to true))
            val action=obj("type" to "resign","side" to side)
            // before the throw for first is decided only `now` ends the match at once
            if(need.str("kind")=="togo")action.put("now",true)
            val result=engine.call("apply",action)
            if(!result.optBoolean("ok") || engine.call("need").str("kind")!="over")return null
            val final=engine.call("snapshotWithHash")
            obj("t" to "act","n" to n,"seq" to seq+1,"a" to action,"h" to final.str("hash"),
                "snap" to final.str("snap"),"over" to true,"claim" to true,"c" to client)
        }
    }
}
