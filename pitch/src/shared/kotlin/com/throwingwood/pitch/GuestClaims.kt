package com.throwingwood.pitch

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * The pitch games played here signed out, each with its seat's proof, for the account that
 * signs in (API.md "Claiming a match"; the web's src/net/guest-games.js): the newest eight.
 * The first account to try one keeps it, and one the api refuses for good is dropped.
 */
class GuestClaims(private val vault:Credentials) {
    private fun all():List<JSONObject> {
        val list=runCatching { JSONArray(vault.read(KEY) ?: "[]") }.getOrDefault(JSONArray())
        // one game, as versions before 4.0 kept it
        val old=runCatching { JSONObject(vault.read(OLD) ?: "") }.getOrNull()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }+listOfNotNull(old)
    }
    private fun save(list:List<JSONObject>) {
        vault.put(KEY,if(list.isEmpty())null else JSONArray(list).toString())
        if(vault.read(OLD)!=null)vault.put(OLD,null)
    }
    private fun JSONObject.same(o:JSONObject)=optString("pitch")==o.optString("pitch") && optInt("n")==o.optInt("n")

    @Synchronized fun keep(pitch:String,n:Int,proof:String) {
        val claim=JSONObject().put("pitch",pitch).put("n",n).put("proof",proof)
        save((listOf(claim)+all().filterNot { it.same(claim) }).take(MOST))
    }
    @Synchronized private fun take(owner:String):List<JSONObject> {
        val list=all()
        if(list.isEmpty())return list
        list.filter { it.optString("forAccount").isEmpty() }.forEach { it.put("forAccount",owner) }
        save(list)
        return list.filter { it.optString("forAccount")==owner }
    }
    @Synchronized private fun drop(claim:JSONObject)=save(all().filterNot { it.same(claim) })

    /** Sends [owner]'s, newest first; how many the api took. Lost ones wait for the next time. */
    suspend fun send(owner:String,post:suspend (JSONObject)->Unit):Int {
        var taken=0
        for(claim in take(owner)) {
            try { post(JSONObject(claim.toString()));taken++ }
            catch(e:CancellationException) { throw e }
            catch(e:Refusal) {
                if(e.status==401)throw e
                if(e.payload.optString("error") !in FINAL)continue
            }
            catch(_:Exception) { continue }
            drop(claim)
        }
        return taken
    }
    private companion object {
        const val KEY="claims"
        const val OLD="claim"
        const val MOST=8
        val FINAL=setOf("claimed","expired","bad-proof","not-yours","bad-message","bad-pitch")
    }
}
