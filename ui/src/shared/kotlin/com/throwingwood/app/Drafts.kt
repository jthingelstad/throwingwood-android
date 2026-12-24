package com.throwingwood.app

import org.json.JSONObject

/** Languages that are written and not offered yet (docs/PORTING.md "A draft language"). Their
 * words are resources that only a build made with -PdraftLanguages has, so in every other build
 * `codes` is empty and no player meets one. */
internal object Drafts {
    private val words:Map<String,JSONObject> = listOf("da","fr","nl").mapNotNull { code ->
        Drafts::class.java.getResourceAsStream("/drafts/$code.json")
            ?.use { code to JSONObject(it.reader().readText()) }
    }.toMap()
    val codes=words.keys.toList()

    private fun text(from:JSONObject?,key:String)=(from?.opt(key) as? String)?.takeIf { it.isNotEmpty() }
    fun name(code:String)=text(words[code],"name")
    fun phrase(code:String,key:String)=text(words[code]?.optJSONObject("phrases"),key)
    fun message(code:String,key:String,form:String):String? {
        val said=words[code]?.optJSONObject("messages")
        val forms=said?.optJSONObject(key) ?: return text(said,key)
        return text(forms,form) ?: text(forms,"other")
    }
}
