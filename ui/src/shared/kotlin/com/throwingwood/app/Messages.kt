package com.throwingwood.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.intl.Locale
import com.throwingwood.renderer.Session
import com.throwingwood.renderer.TimedThrow

/** Regional entries, then language, then English for each individual message. */
class Messages(
    tag:String,
    private val catalog:Map<String,Map<String,Map<String,String>>> = messageCatalog
) {
    private val tags=listOf(tag,tag.substringBefore('-'),"en").distinct()

    operator fun invoke(key:String,vararg values:Pair<String,Int>):String {
        val translations=catalog.getValue(key)
        // All three pilot languages have the same singular for integer totals.
        val form=if(values.any { it.first=="count" && it.second==1 }) "one" else "other"
        val template=tags.firstNotNullOf { translations[it]?.get(form) ?: translations[it]?.get("other") }
        return values.fold(template) { text,(name,value) -> text.replace("{$name}",value.toString()) }
    }
}

@Composable internal fun messages():Messages {
    val tag=Locale.current.toLanguageTag()
    return remember(tag) { Messages(tag) }
}

@Composable internal fun Session.stepLabel(step:TimedThrow.Phase=stroke.phase)=
    if(usesHand)messages()("timedHand."+step.name.lowercase()) else step.name
