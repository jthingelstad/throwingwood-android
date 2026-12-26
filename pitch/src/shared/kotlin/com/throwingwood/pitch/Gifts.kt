package com.throwingwood.pitch

import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/**
 * Gifts of chips and emotes the api gave a signed-in player (web 3.2, backend/api/API.md
 * "Gifts", the web's src/net/news.js and src/ui/look/gift.jsx): what the gift card shows.
 * The words come from the server; only the card's own labels are here, as the web has them.
 */
object Gifts {
    const val BAND="A gift from Throwing Wood"
    const val BAND_MANY="Gifts from Throwing Wood"
    const val NEW_EMOTE="A new emote"
    const val SEVERAL="While you were away"
    const val YOUR_CHIPS="Your chips"
    const val LATER="Later"
    val GO=mapOf(Go.SHOP to "Open the shop",Go.LOCKER to "See it in the Locker",Go.OK to "Got it")
    val TIERS=mapOf("beginner" to "Beginner","club" to "Club","pro" to "Pro","flags" to "Flags")
    private val ID=Regex("^[a-z0-9][a-z0-9-]{0,23}$")

    /** One gift: chips (0 when none) and the emote's id when the catalog knows it. */
    data class Gift(val id:String,val chips:Int,val emote:String?,val title:String,val message:String)
    enum class Kind { CHIPS, EMOTE, SEVERAL }
    enum class Go { SHOP, LOCKER, OK }
    data class View(val kind:Kind,val items:List<Gift>,val go:Go,val chips:Boolean) {
        val ids get()=items.map { it.id }
        val band get()=if(items.size==1) BAND else BAND_MANY
    }

    /** The answer's gifts (oldest first) a card can show: a gift id, and chips or an emote. */
    fun of(answer:JSONObject?):List<JSONObject> {
        val list=answer?.optJSONArray("news") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter {
            it.optString("kind")=="gift" && ID.matches(it.optString("id")) &&
                (whole(it)>0 || text(it,"emote").isNotEmpty())
        }
    }
    /** A string field, "" when absent, null or not a string (org.json reads null as "null"). */
    private fun text(g:JSONObject,k:String)=(g.opt(k) as? String) ?: ""
    private fun whole(g:JSONObject)=g.opt("chips").let { if(it is Int && it>0) it else if(it is Long && it in 1..Int.MAX_VALUE) it.toInt() else 0 }

    /** A gift names an emote, so it waits until the emote catalog has loaded. */
    fun needsCatalog(gifts:List<JSONObject>)=gifts.any { text(it,"emote").isNotEmpty() }

    /** What the card shows: one gift with an emote the catalog knows is the emote card, one
     *  gift otherwise the chips card, more the list; null when there is nothing to show. A gift
     *  whose emote cannot be shown is held back, so it is not in `ids` and never marked seen
     *  before the player saw it: with no [catalog] yet, or one that does not know the emote and
     *  no chips to show in its place. The
     *  go button opens the Shop, or the Locker on the emote's own page (not ADD TO FAVORITES:
     *  every player starts with the free eight, the most there can be); GOT IT where neither can
     *  be done. */
    fun view(gifts:List<JSONObject>,catalog:Boolean,known:(String)->Boolean,shop:Boolean,locker:Boolean):View? {
        val items=gifts.filter { catalog || text(it,"emote").isEmpty() }.map { g->
            val e=text(g,"emote")
            Gift(text(g,"id"),whole(g),e.takeIf { it.isNotEmpty() && known(it) },text(g,"title"),text(g,"message"))
        }.filter { it.chips>0 || it.emote!=null }
        if(items.isEmpty()) return null
        val one=items.singleOrNull()
        val kind=when { one==null->Kind.SEVERAL; one.emote!=null->Kind.EMOTE; else->Kind.CHIPS }
        val go=if(kind==Kind.EMOTE) (if(locker) Go.LOCKER else Go.OK) else if(shop) Go.SHOP else Go.OK
        return View(kind,items,go,items.any { it.chips>0 })
    }

    fun count(n:Int):String=NumberFormat.getIntegerInstance(Locale.US).format(n)
    /** A balance or a price (the web's CHIPS_TEXT.balance): "1,000 chips". */
    fun balance(n:Int)=if(n==1) "1 chip" else "${count(n)} chips"
    /** What a row of the Locker's recent chips shows: null for a gift of only an emote, which paid none. */
    fun amount(entry:JSONObject,count:(Int)->String):String? {
        val n=entry.optInt("amount")
        return if(n==0 && entry.optString("kind")=="gift")null else if(n<0)"−"+count(-n) else (if(n>0)"+" else "")+count(n)
    }
    fun chips(n:Int)=if(n==1) "+1 chip" else "+${count(n)} chips"
}
