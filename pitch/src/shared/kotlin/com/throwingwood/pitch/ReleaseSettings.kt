package com.throwingwood.pitch

import org.json.JSONObject

/** Social rollouts require a JSON true. The older emergency switches are opt-out. */
object ReleaseSettings {
    fun social(file: JSONObject, key: String): Boolean =
        file.opt("schema") == 1 && file.optJSONObject("social")?.opt(key) == true

    fun feature(file: JSONObject, key: String): Boolean =
        file.opt("schema") != 1 || file.optJSONObject("features")?.opt(key) != false

    /** An unavailable store update must never lock out a Preview player. */
    fun onlineUpdate(file: JSONObject, current: String): String? {
        if (file.opt("schema") != 1) return null
        val android = file.optJSONObject("android") ?: return null
        val available = android.opt("appStore") as? String ?: return null
        val floor = android.opt("onlinePlay") as? String ?: return null
        fun version(text: String): List<Int>? {
            val parts = text.split('.')
            if (parts.size != 3) return null
            return parts.map { part ->
                if (part.isEmpty() || part.any { it !in '0'..'9' }) return null
                part.toIntOrNull() ?: return null
            }
        }
        fun compare(a: List<Int>, b: List<Int>) =
            (0..2).firstOrNull { a[it] != b[it] }?.let { a[it].compareTo(b[it]) } ?: 0
        val target = version(floor) ?: return null
        if (compare(target, version(available) ?: return null) > 0) return null
        return if (compare(version(current) ?: return null, target) < 0) available else null
    }
}
