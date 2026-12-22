package com.throwingwood.pitch

/** One lookup per signed-in seat and match, including a finished board installed
 * on rejoin. Only the latest owner may update the card after a suspended call. */
class MatchEnd {
    private class Lookup(val room: Any, val n: Int, val account: String, val made: Long?)
    private var current: Lookup? = null

    fun clear() { current = null }

    fun begin(room: Any, n: Int, account: String, made: Long?=null): (() -> Boolean)? {
        if (n <= 0 || account.isBlank()) return null
        val previous = current
        if (previous?.room === room && previous.n == n && previous.account == account && previous.made == made) return null
        val lookup = Lookup(room, n, account, made)
        current = lookup
        return { current === lookup }
    }

    companion object {
        /** The emote button is in every match a player is in, and hides over a replay (the
         *  web's docs/EMOTES.md): an emote sent there would go nowhere. */
        fun showEmotes(signed: Boolean, enabled: Boolean, replay: Boolean) = signed && enabled && !replay
        fun showPrize(enabled: Boolean, preview: Boolean) = enabled || preview
    }
}
