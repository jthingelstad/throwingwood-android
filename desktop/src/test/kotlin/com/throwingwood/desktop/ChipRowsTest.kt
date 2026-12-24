package com.throwingwood.desktop

import androidx.compose.ui.use
import com.throwingwood.app.*
import com.throwingwood.engine.*
import kotlin.test.*

/** The Locker's words for chips and badge levels are the web's (its src/ui/chips.js and src/net/badges.js). */
class ChipRowsTest {
    private val badges=mapOf("WinStreak" to "Win streak")
    private val emotes=mapOf("popcorn-kubb" to "Popcorn")
    private fun row(entry:org.json.JSONObject,language:String="en")=
        chipRow(entry,Phrases(language),{badges[it]},{emotes[it]})

    @Test fun eachPaymentSaysWhatItWasFor() {
        assertEquals("Win streak badge, Club" to "",
            row(obj("kind" to "badge","amount" to 20,"badge" to "WinStreak","level" to "club")))
        assertEquals("Win streak badge, Got it" to "",
            row(obj("kind" to "badge","amount" to 20,"badge" to "WinStreak","level" to "one")))
        assertEquals("Won against Club Bot" to "10 played + 10 win + 6 standing + 5 streak + 7 beta bonus",
            row(obj("kind" to "match","amount" to 38,"won" to true,"opponent" to "club",
                "parts" to obj("played" to 10,"won" to 10,"standing" to 6,"streak" to 5,"beta" to 7))))
        assertEquals("Played a player" to "10 played",
            row(obj("kind" to "match","amount" to 10,"won" to false,"opponent" to "person","parts" to obj("played" to 10,"won" to 0))))
        assertEquals("Bought Popcorn" to "",row(obj("kind" to "emote","amount" to -250,"emote" to "popcorn-kubb")))
        assertEquals("Bought an emote" to "",row(obj("kind" to "emote","amount" to -250,"emote" to "not-known")))
        assertEquals("A gift" to "With Popcorn",row(obj("kind" to "gift","amount" to 0,"emote" to "popcorn-kubb")))
        assertEquals("A gift" to "",row(obj("kind" to "gift","amount" to 100,"emote" to org.json.JSONObject.NULL)))
    }

    @Test fun everyLanguageHasTheWords() {
        val won=obj("kind" to "match","won" to true,"opponent" to "pro","parts" to obj("played" to 10,"won" to 20))
        assertEquals("Vann mot Proffsbot" to "10 för matchen + 20 för vinst",row(won,"sv"))
        for(language in listOf("sv","de","es")) {
            val tx=Phrases(language)
            for(key in listOf("Won against {0}","Played {0}","{0} badge, {1}","Bought {0}","With {0}","{0} played","{0} win",
                "{0} standing","{0} streak","{0} beta bonus","A gift","a player","an emote","Chips","Not yet"))
                assertTrue(Phrases.has(key) && (key=="Chips" || key!=tx(key)),"$language $key")
        }
    }

    @Test fun aBadgeWithOneLevelIsGotAndNotUnderstood() {
        assertEquals("Got it",Phrases("en").level("one"))
        assertEquals("Erhållet",Phrases("sv").level("one"))
        assertEquals("Erhalten",Phrases("de").level("one"))
        assertEquals("Conseguida",Phrases("es").level("one"))
        assertEquals("Club",Phrases("en").level("club"))
    }

    @Test fun everyModesDayAndPaymentsStandWithKubbs() {
        fun day(id:String,paid:Int,of:Any)=obj("variant" to id,"today" to obj("paid" to paid,"of" to of))
        val chips=obj("balance" to 90,"recent" to org.json.JSONArray(listOf(obj("kind" to "gift"))),"modes" to org.json.JSONArray(listOf(day("baseball",2,2),day("speed",0,20),
            day("power",1,org.json.JSONObject.NULL),day("chess",0,3))),
            "payments" to org.json.JSONArray(listOf(obj("kind" to "match","variant" to "baseball","amount" to 40,"opponent" to "club","won" to true,
                "parts" to obj("played" to 20,"won" to 20)),obj("kind" to "gift"))))
        assertEquals(listOf(ModeDay("Baseball Kubb",2,2),ModeDay("Speed Kubb",0,20)),modeDays(chips))
        assertEquals(2,chipPayments(chips).size)
        assertEquals("Won against Club Bot" to "Baseball Kubb · 20 played + 20 win",row(chipPayments(chips).first()))
        // an answer without the modes is Kubb's alone
        assertEquals(1,chipPayments(obj("recent" to org.json.JSONArray(listOf(obj("kind" to "gift"))))).size)
        assertTrue(modeDays(obj("balance" to 1)).isEmpty())
    }

    @Test fun chipsNotLoadedYetAreNotZero() {
        assertFalse(chipsKnown(obj()))
        assertTrue(chipsKnown(obj("balance" to 0)))
    }

    /** The wood chip is the web's picture, at each size a screen has, not a disc drawn here. */
    @Test fun theChipIsThePicture() {
        for(size in listOf(72,144,288)) {
            val file=if(size==72)"/chip.png" else "/chip-$size.png"
            assertEquals(size,javax.imageio.ImageIO.read(checkNotNull(Game::class.java.getResource(file)) { file }).width)
        }
        val shown=androidx.compose.ui.ImageComposeScene(72,72,androidx.compose.ui.unit.Density(72/58f)) { ChipIcon() }.use { scene ->
            javax.imageio.ImageIO.read(scene.render().encodeToData()!!.bytes.inputStream())
        }
        val picture=javax.imageio.ImageIO.read(Game::class.java.getResource("/chip.png"))
        for((x,y) in listOf(36 to 36,20 to 36,36 to 58)) {
            val a=java.awt.Color(shown.getRGB(x,y));val b=java.awt.Color(picture.getRGB(x,y))
            assertTrue(listOf(a.red-b.red,a.green-b.green,a.blue-b.blue).all { kotlin.math.abs(it)<=6 },"$x,$y: $a is not $b")
        }
    }
}
