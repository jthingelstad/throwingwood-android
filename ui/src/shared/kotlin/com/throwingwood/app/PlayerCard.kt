package com.throwingwood.app

import com.throwingwood.engine.*
import org.json.JSONObject

/** The picker's order, the web's and the iPhone's: a scene's king, kubb and baton together,
 *  and Techno, the one scene with two kubbs, last so its kubbs stand side by side. */
fun avatarChoices(all:List<JSONObject>):List<JSONObject> {
    val four=all.filter{it.has("team")}.map{it.str("scene")}.toSet()
    return all.filter{it.str("scene") !in four}+all.filter{it.str("scene") in four}
}

/** The picture of a pitch member's king: on the card the pitch server puts beside `me` (its
 *  PROTOCOL.md "What others see"). A guest has none. A card from before the avatars names a scene. */
fun memberFace(member:org.json.JSONObject?):String {
    val king=(member?.optJSONObject("card")?.optString("king") ?: "").ifEmpty { "day" }
    return "Art/avatars/"+(if('-' in king)king else "$king-king")+"-256.png"
}
