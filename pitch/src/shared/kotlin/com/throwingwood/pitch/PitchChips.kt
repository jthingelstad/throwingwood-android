package com.throwingwood.pitch

import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * What a match on a shared pitch paid, for its end card's chips row (the web's
 * src/net/pitch-chips.js, throwingwood-web#552; playtest 2026-12-19: "After a multiplayer
 * game on an online pitch the game doesn't display the chips and badges earned"). A device
 * match's payment comes back with `POST game`'s `reward`; a pitch's match is paid by the api
 * when it verifies the result, seconds to half a minute after the end, and nothing tells the
 * app. So the app asks `GET account/chips` a few times after the end for the match payment
 * that names this match (`pitch` and `n` on a pitch match's `recent` entry, from its ledger
 * key: never guessed from when it was paid, which a match before it, verified late, could share).
 */
object PitchChips {
    /** The waits before each ask, in ms: the web's pitchChipsTune.waits (about 75 s in all). */
    val WAITS=listOf(2000L,3000L,5000L,8000L,10000L,12000L,15000L,20000L)

    /** Match [n] of pitch [pitch]'s payment in [answer] (account/chips): `{ amount, balance }`, or null. */
    fun paymentFor(answer:JSONObject?,pitch:String,n:Int):JSONObject? {
        val recent=answer?.optJSONArray("recent") ?: return null
        val hit=(0 until recent.length()).mapNotNull { recent.optJSONObject(it) }.firstOrNull {
            it.optString("kind")=="match" && it.optString("pitch")==pitch &&
                whole(it.opt("n"))==n && (whole(it.opt("amount")) ?: 0)>0
        } ?: return null
        val balance=whole(answer.opt("balance"))?.takeIf { it>=0 } ?: return null
        return JSONObject().put("amount",whole(hit.opt("amount"))).put("balance",balance)
    }
    private fun whole(v:Any?):Int?=when(v) {
        is Int -> v
        is Long -> v.takeIf { it in 0..Int.MAX_VALUE }?.toInt()
        else -> null
    }

    /**
     * Asks [mine] (account/chips, null signed out) after each of [waits] until match [n] of
     * [pitch] is paid, while [still] (the end card is still this match's). The payment with
     * the whole answer, or null: signed out, nothing paid (the sixth match of the day), or not
     * paid within the tries. A refused call is tried again at the next wait.
     */
    suspend fun payment(mine:suspend ()->JSONObject?,pitch:String,n:Int,still:()->Boolean={ true },
                        waits:List<Long> = WAITS):Pair<JSONObject,JSONObject>? {
        for (wait in waits) {
            delay(wait)
            if (!still()) return null
            val answer=try { mine() } catch(e:kotlinx.coroutines.CancellationException) { throw e } catch(e:Exception) { continue }
                ?: return null
            paymentFor(answer,pitch,n)?.let { return it to answer }
        }
        return null
    }
}
