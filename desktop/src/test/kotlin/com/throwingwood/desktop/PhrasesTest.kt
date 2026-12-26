package com.throwingwood.desktop

import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.pitch.AccountWords
import com.throwingwood.pitch.GameLog
import com.throwingwood.pitch.Refusal
import org.json.JSONArray
import java.io.File
import kotlin.test.*

class PhrasesTest {
    private val de=Phrases("de")
    private val sv=Phrases("sv")
    private val es=Phrases("es")

    @Test fun everyLiteralLookupOnBothPlatformsHasTranslations() {
        val literal=Regex("""\b(?:tx|invoke)\("([^"]+)"(?=[,)])""")
        val source=File("../ui/src")
        val keys=source.walkTopDown().filter { it.extension=="kt" && it.name !in listOf("WebPhrases.kt","NativePhrases.kt") }
            .flatMap { literal.findAll(it.readText()).map { m->m.groupValues[1] } }.toSet()
        assertTrue(keys.size>300,"Expected the shared, Android and desktop UI sources")
        assertEquals(emptySet(),keys.filterNot(Phrases::has).toSet())
        val slot=Regex("""\{[0-9]+}""")
        for(key in keys+AccountWords.WORDS.values) {
            assertTrue(Phrases.has(key),key)
            for(tx in listOf(sv,de,es)) {
                val translated=tx(key)
                assertTrue(translated.isNotBlank(),key)
                // a slot joined to an English word or a name is its ending ("land{1}", "{0}{1} turn"): another language may need none
                val ending=Regex("""(?<=[a-z}])\{[0-9]+}""").findAll(key).map {it.value}.toSet()
                val said=slot.findAll(translated).map {it.value}.toList()
                assertEquals(slot.findAll(key).map {it.value}.filter {it !in ending || it in said}.sorted().toList(),said.sorted(),key)
            }
        }
    }

    /** About says what the web's contract/about.json says, in every language, with its links. */
    @Test fun aboutsCreditsAreTheWebs() {
        val web=org.json.JSONObject(File("../pitch/src/androidUnitTest/resources/about.json").readText()).getJSONObject("languages")
        assertEquals(web.keySet(),aboutCredits.keys)
        for((language,credits) in aboutCredits) {
            val blocks=web.getJSONArray(language)
            assertEquals(blocks.length(),credits.size,language)
            credits.forEachIndexed {n,credit->
                val block=blocks.getJSONObject(n)
                assertEquals(block.getString("kind"),credit.kind.name.lowercase())
                assertEquals(block.getJSONArray("parts").map {it as org.json.JSONObject;CreditPart(it.getString("text"),it.optString("href").ifEmpty {null})},credit.parts.toList())
            }
        }
    }

    @Test fun controlsUseTheSelectedLanguageAndKeepUnknownLabels() {
        assertEquals("AJUSTES",es("SETTINGS"))
        assertEquals("OPEN",Phrases("en")("OPEN (action)"))
        assertEquals("ÖFFNEN",de("OPEN (action)"))
        assertEquals("Raso",Phrases("es-MX")("Drive"))
        assertEquals("RASO",Phrases("es-ES")("DRIVE"))
        assertEquals("INCL.",es("TILT"))
        assertEquals("Inclinación",es("Tilt"))
        assertEquals("VIENTO 4 M/S",es.wind("WIND 4 M/S"))
        assertEquals("1 DERRIBADO",es.verdict("1 DOWN"))
        assertEquals("2 DERRIBADOS",es.verdict("2 DOWN"))
        assertEquals("1 KUBB DE CASTIGO",es.verdict("1 PUNISHMENT KUBBS"))
        assertEquals("17 MS TARDE",es.timing("17 MS LATE"))
        assertEquals("2,50",es.decimal(2.5,2))
        assertEquals("1.ª",es.inning(1))
        assertEquals("6",sv.inning(6))
        assertEquals("1 ficha",es.balance(1))
        assertEquals("+2 fichas",es.chips(2))
        assertEquals("Bot de club 3",es.botName("Club Bot 3","beginner"))
        assertEquals("Insignias de modos",es("Mode badges"))
        assertEquals("DESMONTAR EL CAMPO",es("PULL UP STAKES"))
        assertEquals("¿Desmontar el campo?",es("Pull up stakes?"))
        assertEquals("Einstellungen",de("Settings"))
        assertEquals("INSTÄLLNINGAR",sv("SETTINGS"))
        assertEquals("KRAFT PASST",de("POWER ON"))
        assertEquals("VIND 4 M/S",sv.wind("WIND 4 M/S"))
        assertEquals("2 GEFALLEN",de.verdict("2 DOWN"))
        assertEquals("3 UTE: KASTA IGEN",sv.verdict("3 OUT: THROW AGAIN"))
        assertEquals("2 STRAFKUBBS",de.verdict("2 PUNISHMENT KUBBS"))
        assertEquals("17 MS ZU SPÄT",de.timing("17 MS LATE"))
        assertEquals("2,50",sv.decimal(2.5,2))
        assertEquals("1 Chip",de.balance(1))
        assertEquals("+1.500 Chips",de.chips(1500))
        assertEquals("Vereinsbot 3",de.botName("Club Bot 3","beginner"))
        assertEquals("Club Bot",shownSide("Computer","club"))
        assertEquals("Klubbot",shownSide("Computer","club",sv))
        assertEquals("Club Bot",shownSide("Club Bot","club",sv))
        assertEquals("Offline vNext",de("Offline vNext"))
        assertEquals("Name {0} / Settings",de("{0} / {1}","Name {0}","Settings"))
    }

    @Test fun namesAndSuggestionsStayLiteralEvenIfTheyAreDictionaryWords() {
        val log=obj("kind" to "pitch","pitch" to obj("name" to "Settings"),
            "won" to true,"vs" to JSONArray(listOf("You","{0}")))
        assertEquals("Settings",GameLog.pitchTitle(log){de(it)})
        assertEquals("Gewonnen gegen You, {0}",GameLog.rowWords(log){de(it)})
        val refusal=Refusal(400,obj("error" to "bad-name","suggestions" to JSONArray(listOf("Settings","Play"))))
        val answer=assertNotNull(AccountWords.of(refusal){sv(it)})
        assertTrue(answer.endsWith("Settings, Play"))
        assertFalse(answer.startsWith(AccountWords.WORDS.getValue("bad-name")))
        val end=obj("winner" to obj("winner" to "A","turns" to 4),
            "standing" to obj("A" to 1),"how" to "Settings toppled the king")
        val name={ side:String -> if(side=="A") "Settings" else "{1}" }
        assertEquals("Settings toppled the king on turn 4. {1} had 1 kubb left.",endSentence(end,name=name))
        assertEquals("Settings derribó al rey en el turno 4. A {1} le quedaba 1 kubb.",endSentence(end,es,name=name))
        assertEquals("Settings hat den König in Zug 4 umgeworfen. {1} hatte noch 1 Kubb.",endSentence(end,de,name=name))
        assertEquals("Du hast den König in Zug 4 umgeworfen. {1} hatte noch 1 Kubb.",endSentence(end,de,"A",name))
        assertEquals("Settings hat den König in Zug 4 umgeworfen. Du hattest noch 1 Kubb.",endSentence(end,de,"B",name))
        end.put("how","B resigned")
        assertEquals("{1} gav upp i omgång 4.",endSentence(end,sv,name=name))
    }
}
