package com.throwingwood.app

import com.throwingwood.engine.*
import org.json.JSONObject

/** The picker's order, the web's and the iPhone's: a scene's king, kubb and baton together,
 *  and Techno, the one scene with two kubbs, last so its kubbs stand side by side. */
fun avatarChoices(all:List<JSONObject>):List<JSONObject> {
    val four=all.filter{it.has("team")}.map{it.str("scene")}.toSet()
    return all.filter{it.str("scene") !in four}+all.filter{it.str("scene") in four}
}
