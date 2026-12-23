package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject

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

    fun due(serverNow:Long,need:JSONObject)=serverNow>=at && need.str("side")==side &&
        need.str("kind") in listOf("throw","variant")

    fun canEnd(need:JSONObject,serverNow:Long,snap:String)=due(serverNow,need) &&
        JSONObject(snap).child("save").child("game").str("attacker")==side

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
            val result=engine.call("apply",action)
            if(!result.optBoolean("ok") || engine.call("need").str("kind")!="over")return null
            val final=engine.call("snapshotWithHash")
            obj("t" to "act","n" to n,"seq" to seq+1,"a" to action,"h" to final.str("hash"),
                "snap" to final.str("snap"),"over" to true,"claim" to true,"c" to client)
        }
    }
}
