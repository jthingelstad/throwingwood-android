package com.throwingwood.pitch

/**
 * When the app asks for gifts again (API.md "The gift screen"): as the account is heard and
 * each time the player comes back, at most every five minutes for an account. An ask that
 * failed counts for nothing, so the next return asks again. [now] is in milliseconds and must
 * go on while the device sleeps.
 */
class GiftAsks(private val now:()->Long) {
    private var whose=""
    private var at:Long?=null
    private var busy=""

    /** True when [account] may be asked for now; the caller then owes an [end]. */
    fun begin(account:String):Boolean {
        if(account.isEmpty() || busy==account) return false
        val last=at
        if(whose==account && last!=null && now()-last<AGAIN_MS) return false
        busy=account; whose=account; at=now()
        return true
    }
    /** The ask for [account] is over; not [answered], the next return asks again. */
    fun end(account:String,answered:Boolean) {
        if(busy==account) busy=""
        if(!answered && whose==account) at=null
    }
    /** Signed out: whoever signs in next is asked for at once. */
    fun forget() { whose=""; at=null; busy="" }

    companion object { const val AGAIN_MS=5*60_000L }
}
