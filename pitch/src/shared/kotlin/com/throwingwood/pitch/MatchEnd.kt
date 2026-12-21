package com.throwingwood.pitch

/** One lookup per signed-in seat and match, including a finished board installed
 * on rejoin. Only the latest owner may update the card after a suspended call. */
class MatchEnd {
    private class Lookup(val room: Any, val n: Int, val account: String)
    private var current: Lookup? = null

    fun clear() { current = null }

    fun begin(room: Any, n: Int, account: String): (() -> Boolean)? {
        if (n <= 0 || account.isBlank()) return null
        val previous = current
        if (previous?.room === room && previous.n == n && previous.account == account) return null
        val lookup = Lookup(room, n, account)
        current = lookup
        return { current === lookup }
    }

    companion object {
        fun showPrize(enabled: Boolean, preview: Boolean) = enabled || preview
    }
}
