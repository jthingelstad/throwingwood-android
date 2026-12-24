package com.throwingwood.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.throwingwood.engine.*
import com.throwingwood.pitch.*
import org.json.JSONObject

/** The web's sentences for chips (its src/ui/chips.js, translated in src/game/sentences.json
 *  and game-words.json), which contract/words.json does not carry. */
internal val chipWords=mapOf(
    "Won against {0}" to Translation("Vann mot {0}","Gegen {0} gewonnen","Victoria contra {0}","Vandt over {0}","Victoire contre {0}","Gewonnen van {0}"),
    "Played {0}" to Translation("Spelade mot {0}","Gespielt gegen {0}","Partida contra {0}","Spillede mod {0}","Partie contre {0}","Gespeeld tegen {0}"),
    "{0} badge, {1}" to Translation("Märke: {0}, {1}","Abzeichen {0}, {1}","Insignia {0}, {1}","Mærke: {0}, {1}","Badge {0}, {1}","Badge {0}, {1}"),
    "Bought {0}" to Translation("Köpte {0}","{0} gekauft","Compraste {0}","Købte {0}","Achat : {0}","{0} gekocht"),
    "With {0}" to Translation("Med {0}","Mit {0}","Con {0}","Med {0}","Avec {0}","Met {0}"),
    "{0} played" to Translation("{0} för matchen","{0} fürs Spielen","{0} por jugar","{0} for kampen","{0} pour la partie","{0} voor spelen"),
    "{0} win" to Translation("{0} för vinst","{0} für den Sieg","{0} por ganar","{0} for sejren","{0} pour la victoire","{0} voor winst"),
    "{0} standing" to Translation("{0} för stående kubbar","{0} für stehende Kubbs","{0} por los kubbs en pie","{0} for stående kubber","{0} pour les kubbs debout","{0} voor staande kubbs"),
    "{0} streak" to Translation("{0} för segersviten","{0} für die Siegesserie","{0} por la racha","{0} for sejrsrækken","{0} pour la série","{0} voor je reeks"),
    "{0} beta bonus" to Translation("{0} betabonus","{0} Betabonus","{0} por la beta","{0} i betabonus","{0} de bonus bêta","{0} bètabonus"),
)

/** The account's chips have been read: until then there is no balance to show, not a balance of 0. */
fun chipsKnown(chips:JSONObject)=chips.has("balance")

/** A game mode's name by its variant, or null for Kubb and for one this app does not know. */
internal fun modeName(variant:String)=when(variant) {
    // its games are paid as one
    KubbMode.SPEED.id -> "Speed Kubb"
    else -> KubbMode.entries.find {it!=KubbMode.KUBB && it.id==variant}?.title
}
/** The newest payments, the modes' among Kubb's. */
fun chipPayments(chips:JSONObject)=if(chips.has("payments"))chips.items("payments") else chips.items("recent")
data class ModeDay(val name:String,val paid:Int,val of:Int)
/** Each mode's paid games today, for the modes this app knows that have a limit. */
fun modeDays(chips:JSONObject)=chips.items("modes").mapNotNull {
    val today=it.child("today")
    val name=modeName(it.str("variant"))
    if(name==null || today.optInt("of")<=0)null
    else ModeDay(name,today.optInt("paid").coerceIn(0,today.optInt("of")),today.optInt("of"))
}

/** A row of the Locker's recent chips: what it was for, and a second line ("" for none). */
fun chipRow(entry:JSONObject,tx:Phrases,badge:(String)->String?,emote:(String)->String?):Pair<String,String> {
    fun emoteName()=tx(emote(entry.str("emote")) ?: "an emote")
    return when(entry.str("kind")) {
        "match" -> {
            val opponent=entry.str("opponent")
            val who=if(opponent=="person")tx("a player") else tx.bot(opponent.takeIf { it in ranks } ?: "beginner")
            tx(if(entry.optBoolean("won"))"Won against {0}" else "Played {0}",who) to
                listOfNotNull(modeName(entry.str("variant")),chipParts(entry.child("parts"),tx).ifEmpty {null}).joinToString(" · ")
        }
        "emote" -> tx("Bought {0}",emoteName()) to ""
        "gift" -> tx("A gift") to if(entry.str("emote").isEmpty())"" else tx("With {0}",emoteName())
        else -> tx("{0} badge, {1}",tx(badge(entry.str("badge")) ?: entry.str("badge")),tx.level(entry.str("level"))) to ""
    }
}
private fun chipParts(parts:JSONObject,tx:Phrases)=
    listOf("played" to "{0} played","won" to "{0} win","standing" to "{0} standing","streak" to "{0} streak","beta" to "{0} beta bonus")
        .filter { (key)->parts.optInt(key)>0 }.joinToString(" + ") { (key,words)->tx(words,parts.optInt(key)) }

/** The web's chip pictures by their own pixels across (scripts/vendor.py), smallest first. */
private val chipFiles=listOf(72 to "chip.png",144 to "chip-144.png",288 to "chip-288.png")
/** The smallest chip picture that covers [px] pixels, so none is drawn enlarged. */
internal fun chipFile(px:Float)=(chipFiles.firstOrNull { it.first>=px } ?: chipFiles.last()).second
/** The wood chip, [size] across. */
@Composable internal fun Chip(size:Dp,desc:String?=null)=
    Art(chipFile(with(LocalDensity.current) { size.toPx() }),Modifier.size(size),desc)
