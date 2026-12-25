package com.throwingwood.app

import androidx.compose.runtime.staticCompositionLocalOf
import java.text.NumberFormat
import java.util.Locale

internal val LocalPhrases=staticCompositionLocalOf { Phrases("en") }

internal data class Translation(val sv:String,val de:String,val es:String,val da:String,val fr:String,val nl:String)

/** Only look up authored labels. User input, player names and codes are arguments,
 * never lookup keys. A single replacement pass also keeps braces in names literal. */
class Phrases(language:String) {
    val language=LanguagePreference.resolve(listOf(language))
    companion object {
        private val slot=Regex("""\{([0-9]+)\}""")
        private val phrases by lazy { webPhrases()+nativePhrases()+chipWords }
        private val folded by lazy { phrases.keys.associateBy { it.trim().lowercase() } }
        fun has(key:String)=key.trim().lowercase() in folded
    }
    val locale:Locale=Locale.forLanguageTag(this.language)

    operator fun invoke(source:String,vararg args:Any?):String {
        // "OPEN (action)": what stands in brackets tells two words apart, and is never shown
        val text=if(language=="en")source.removeSuffix(" (action)").removeSuffix(" (baseball)").removeSuffix(" (race)") else translated(source)
        if(args.isEmpty())return text
        return slot.replace(text) { match ->
            args.getOrNull(match.groupValues[1].toInt())?.toString() ?: match.value
        }
    }

    private fun translated(source:String):String {
        val key=source.trim()
        if(key.isEmpty())return source
        val exact=phrases[source]
        val found=if(exact!=null)source else if(key in phrases)key else folded[key.lowercase()] ?: return source
        val row=phrases.getValue(found)
        val value=when(language) {
            "sv" -> row.sv
            "de" -> row.de
            "es" -> row.es
            "da" -> row.da
            "fr" -> row.fr
            "nl" -> row.nl
            else -> return source
        }
        val shown=if(key==key.uppercase() && key.any { it.isLetter() })value.uppercase(locale) else value
        return if(exact!=null)shown else source.replaceFirst(key,shown.trim())
    }

    /** The engine's session.short output can start with a count. Keep the engine
     * value intact for the replay and localize the display at the last step. */
    fun verdict(source:String):String {
        val count=source.substringBefore(" ").toIntOrNull() ?: return invoke(source)
        return when(source.substringAfter(" ")) {
            "DOWN" -> if(count==1)invoke("1 DOWN") else invoke("{0} DOWN",count)
            "OUT: THROW AGAIN" -> invoke("{0} OUT: THROW AGAIN",count)
            "PUNISHMENT KUBBS" -> if(count==1)invoke("1 PUNISHMENT KUBB") else invoke("{0} PUNISHMENT KUBBS",count)
            else -> invoke(source)
        }
    }

    fun wind(source:String):String {
        val speed=source.removePrefix("WIND ").removeSuffix(" M/S")
        return if(source=="WIND $speed M/S" && speed.toIntOrNull()!=null)invoke("WIND {0} M/S",speed) else source
    }

    fun timing(source:String):String {
        val ms=source.substringBefore(" MS ")
        if(ms.toIntOrNull()==null)return invoke(source)
        return when(source.removePrefix(ms)) {
            " MS EARLY" -> invoke("{0} MS EARLY",ms)
            " MS LATE" -> invoke("{0} MS LATE",ms)
            else -> source
        }
    }

    fun inning(n:Int)=if(language=="es")"$n.ª" else n.toString()
    /** An inning's place in a sentence, "4th" (the web's languages/index.js `ordinal`). */
    fun place(n:Int)=when(language) {
        "en" -> "$n"+(if(n%100 in 11..13)"th" else when(n%10) {1->"st";2->"nd";3->"rd";else->"th"})
        "sv" -> "$n"+(if(n%10 in 1..2 && n%100 !in 11..12)":a" else ":e")
        "es" -> "$n.ª"
        "fr" -> if(n>1)"${n}e" else "${n}re"
        "nl" -> "${n}e"
        else -> "$n."
    }
    /** Where somebody finished a race, "7th". */
    fun finish(n:Int)=when(language) {
        "es" -> "$n.º"
        "fr" -> if(n>1)"${n}e" else "${n}er"
        else -> place(n)
    }
    /** A half of an inning, "Bottom 5th" (the web's halfName): [word] is "Top" or "Bottom", said. */
    fun half(word:String,n:Int)=word+" "+when(language) {
        "da" -> "af $n."
        "fr" -> "de la "+place(n)
        "nl" -> "${n}e inning"
        else -> place(n)
    }
    fun count(n:Int)=NumberFormat.getIntegerInstance(locale).format(n)
    fun balance(n:Int)=if(n==1)invoke("1 chip") else invoke("{0} chips",count(n))
    fun chips(n:Int)="+"+balance(n)
    /** A badge's level. The one of a badge with a single level is "Got it": had, not the "Got it" of
     * a button, which the other languages say as "I understand" (the web's "earned.Got it"). */
    fun level(level:String)=when {
        level!="one" -> invoke(level.title())
        language=="sv" -> "Erhållet"
        language=="de" -> "Erhalten"
        language=="es" -> "Conseguida"
        language=="da" -> "Opnået"
        language=="fr" -> "Obtenu"
        language=="nl" -> "Behaald"
        else -> "Got it"
    }
    fun games(n:Int)=if(n==1)invoke("1 game") else invoke("{0} games",count(n))
    fun bot(level:String)=invoke(level.title()+" Bot")
    fun botName(name:String,level:String):String {
        val builtIn=Regex("^(Beginner|Club|Pro) Bot( [1-9][0-9]?)?$").matchEntire(name)
        return if(builtIn==null) bot(level) else bot(builtIn.groupValues[1])+builtIn.groupValues[2]
    }

    fun decimal(n:Double,digits:Int)=NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits=digits
        maximumFractionDigits=digits
        isGroupingUsed=false
    }.format(n)
}

private val supportedPhrases=LanguagePreference.choices.associateWith(::Phrases)
internal val GameCore.phrases get()=supportedPhrases.getValue(language.effective)
