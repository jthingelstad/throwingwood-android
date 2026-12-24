package com.throwingwood.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.throwingwood.renderer.Session
import com.throwingwood.renderer.TimedThrow

/** Regional entries, then language, then English for each individual message. */
class Messages(
    tag:String,
    private val catalog:Map<String,Map<String,Map<String,String>>> = messageCatalog
) {
    private companion object { val placeholder=Regex("""\{([a-zA-Z]+)\}""") }
    private val tags=listOf(tag,tag.replace('_','-').substringBefore('-').lowercase(),"en").distinct()

    operator fun invoke(key:String,vararg values:Pair<String,Any>):String {
        if(key.startsWith("language.") && key !in catalog)Drafts.name(key.substringAfter("."))?.let { return it }
        val translations=catalog.getValue(key)
        // Each supported language uses a singular for an integer total of one.
        val form=if(values.any { it.first=="count" && it.second==1 }) "one" else "other"
        val template=tags.firstNotNullOf {
            translations[it]?.get(form) ?: translations[it]?.get("other") ?: Drafts.message(it,key,form)
        }
        if(values.isEmpty())return template
        // One pass keeps player-provided names literal, including braces.
        val args=values.toMap()
        return placeholder.replace(template) { match -> args.getValue(match.groupValues[1]).toString() }
    }
}

@Composable internal fun messages():Messages {
    val tag=LocalGame.current.language.effective
    return remember(tag) { Messages(tag) }
}

@Composable internal fun Session.stepLabel(step:TimedThrow.Phase=stroke.phase)=
    if(usesHand)messages()("timedHand."+step.name.lowercase()) else LocalPhrases.current(step.name)
