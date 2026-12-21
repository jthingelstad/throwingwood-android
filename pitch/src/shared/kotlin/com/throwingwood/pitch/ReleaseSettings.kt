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
        val target = version(floor) ?: return null
        if (compare(target, version(available) ?: return null) > 0) return null
        return if (compare(version(current) ?: return null, target) < 0) available else null
    }

    /** Whether a build may play online: free to, asked to update first, or kept offline. */
    enum class Online { OPEN, UPDATE, OFF }

    /**
     * A production Steam build's verdict, from the file's `steam` block (`appStore`, the
     * newest version on Steam; `onlinePlay`, the oldest that may play online, or null for
     * none). The opposite default from Android's: no file, no block, or a value this build
     * cannot read keeps it offline, so a file written before Steam never lets it play. A
     * floor above the newest version on Steam is offline too: there is nothing to update to.
     */
    fun steamOnline(file: JSONObject, current: String): Online {
        if (file.opt("schema") != 1) return Online.OFF
        val steam = file.optJSONObject("steam") ?: return Online.OFF
        if (!steam.has("onlinePlay")) return Online.OFF
        if (steam.isNull("onlinePlay")) return Online.OPEN
        val floor = version(steam.opt("onlinePlay")) ?: return Online.OFF
        if (compare(version(current) ?: return Online.OFF, floor) >= 0) return Online.OPEN
        val available = version(steam.opt("appStore")) ?: return Online.OFF
        return if (compare(available, floor) >= 0) Online.UPDATE else Online.OFF
    }

    private fun version(value: Any?): List<Int>? {
        val parts = (value as? String ?: return null).split('.')
        if (parts.size != 3) return null
        return parts.map { part ->
            if (part.isEmpty() || part.any { it !in '0'..'9' }) return null
            part.toIntOrNull() ?: return null
        }
    }

    private fun compare(a: List<Int>, b: List<Int>) =
        (0..2).firstOrNull { a[it] != b[it] }?.let { a[it].compareTo(b[it]) } ?: 0
}
