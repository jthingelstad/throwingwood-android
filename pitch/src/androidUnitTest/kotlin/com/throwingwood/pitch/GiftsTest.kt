package com.throwingwood.pitch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GiftsTest {
    private fun answer(vararg gifts:String)=JSONObject("""{"news":[${gifts.joinToString(",")}],"balance":1240}""")
    private val chips="""{"id":"christmas-2026","kind":"gift","chips":1000,"emote":null,"title":"Merry Christmas","message":"A thousand chips.","at":1}"""
    private val emote="""{"id":"test-gift-2","kind":"gift","chips":0,"emote":"popcorn-kubb","title":"A gift","message":"Enjoy it.","at":2}"""
    private val known={id:String-> id=="popcorn-kubb"}

    @Test fun keepsOnlyGiftsACardCanShow() {
        val list=Gifts.of(answer(chips,
            """{"id":"Bad Id","kind":"gift","chips":5}""",
            """{"id":"news-1","kind":"note","chips":5}""",
            """{"id":"empty","kind":"gift","chips":0,"emote":null}""",
            """{"id":"half","kind":"gift","chips":1.5}""",
            emote))
        assertEquals(listOf("christmas-2026","test-gift-2"),list.map { it.getString("id") })
        assertTrue(Gifts.of(null).isEmpty())
        assertTrue(Gifts.of(JSONObject("""{"balance":3}""")).isEmpty())
    }

    @Test fun oneChipsGiftIsTheChipsCardWithTheShop() {
        val v=Gifts.view(Gifts.of(answer(chips)),true,known,shop=true,locker=true)!!
        assertEquals(Gifts.Kind.CHIPS,v.kind)
        assertEquals(Gifts.Go.SHOP,v.go)
        assertTrue(v.chips)
        assertEquals("A gift from Throwing Wood",v.band)
        assertEquals("Merry Christmas",v.items[0].title)
        assertEquals("A thousand chips.",v.items[0].message)
        assertEquals(Gifts.Go.OK,Gifts.view(Gifts.of(answer(chips)),true,known,shop=false,locker=true)!!.go)
    }

    @Test fun oneKnownEmoteIsTheEmoteCard() {
        val v=Gifts.view(Gifts.of(answer(emote)),true,known,shop=true,locker=true)!!
        assertEquals(Gifts.Kind.EMOTE,v.kind)
        assertEquals("popcorn-kubb",v.items[0].emote)
        assertEquals(Gifts.Go.LOCKER,v.go)
        assertEquals("See it in the Locker",Gifts.GO.getValue(v.go))
        assertFalse(v.chips)
        assertEquals(Gifts.Go.OK,Gifts.view(Gifts.of(answer(emote)),true,known,shop=true,locker=false)!!.go)
    }

    @Test fun anEmoteTheCatalogDoesNotKnowShowsOnlyItsChips() {
        val both="""{"id":"both","kind":"gift","chips":50,"emote":"new-one","title":"","message":""}"""
        val v=Gifts.view(Gifts.of(answer(both)),true,known,true,true)!!
        assertEquals(Gifts.Kind.CHIPS,v.kind)
        assertNull(v.items[0].emote)
        // nothing left to show: no card
        assertNull(Gifts.view(Gifts.of(answer("""{"id":"x","kind":"gift","chips":0,"emote":"new-one"}""")),true,known,true,true))
    }

    @Test fun severalAreTheListWithEveryIdToMarkSeen() {
        val v=Gifts.view(Gifts.of(answer(chips,emote)),true,known,true,true)!!
        assertEquals(Gifts.Kind.SEVERAL,v.kind)
        assertEquals("Gifts from Throwing Wood",v.band)
        assertEquals(listOf("christmas-2026","test-gift-2"),v.ids)
        assertEquals(Gifts.Go.SHOP,v.go)
        assertTrue(v.chips)
    }

    @Test fun anEmoteGiftWaitsForTheCatalog() {
        assertTrue(Gifts.needsCatalog(Gifts.of(answer(chips,emote))))
        assertFalse(Gifts.needsCatalog(Gifts.of(answer(chips))))
        // held back: no card, or a card without it, so its id is never marked seen
        val both="""{"id":"both","kind":"gift","chips":50,"emote":"popcorn-kubb","title":"","message":""}"""
        assertNull(Gifts.view(Gifts.of(answer(emote)),false,known,true,true))
        assertNull(Gifts.view(Gifts.of(answer(both)),false,known,true,true))
        assertEquals(listOf("christmas-2026"),Gifts.view(Gifts.of(answer(chips,emote)),false,known,true,true)!!.ids)
        val unknown="""{"id":"later","kind":"gift","chips":0,"emote":"new-one"}"""
        assertEquals(listOf("christmas-2026"),Gifts.view(Gifts.of(answer(chips,unknown)),true,known,true,true)!!.ids)
    }

    @Test fun chipsWords() {
        assertEquals("+1,000 chips",Gifts.chips(1000))
        assertEquals("+1 chip",Gifts.chips(1))
        assertEquals("100,000",Gifts.count(100000))
        assertEquals("1,000 chips",Gifts.balance(1000))
        assertEquals("1 chip",Gifts.balance(1))
        assertEquals("0 chips",Gifts.balance(0))
    }

    /** The Locker's recent chips: only a gift that paid no chips goes without an amount. */
    @Test fun aGiftOfOnlyAnEmoteShowsNoAmount() {
        fun row(kind:String,amount:Int)=Gifts.amount(JSONObject().put("kind",kind).put("amount",amount).put("emote","wave-1")) {"%,d".format(java.util.Locale.US,it)}
        assertNull(row("gift",0))
        assertEquals("+1,000",row("gift",1000))
        assertEquals("0",row("match",0))
        assertEquals("−300",row("emote",-300))
        assertEquals("+4",row("match",4))
    }
}
