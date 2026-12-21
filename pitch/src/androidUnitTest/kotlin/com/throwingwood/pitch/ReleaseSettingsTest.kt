package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReleaseSettingsTest {
    @Test fun onlyExplicitTrueEnablesSocial() {
        val flags = JSONObject()
        val file = JSONObject().put("schema", 1).put("social", flags).put("features", flags)
        for (value in listOf(null, "true", 1, false, JSONObject.NULL)) {
            flags.put("flag", value)
            assertFalse(ReleaseSettings.social(file, "flag"))
            assertEquals(value != false, ReleaseSettings.feature(file, "flag"))
        }
        flags.put("flag", true)
        assertTrue(ReleaseSettings.social(file, "flag"))
        assertFalse(ReleaseSettings.social(file.put("schema", 2), "flag"))
    }

    @Test fun onlyAnAvailableAndroidReleaseCanRequireAnOnlineUpdate() {
        val app = JSONObject().put("onlinePlay", "3.10.0")
        val file = JSONObject().put("schema", 1).put("android", app)
        fun required() = ReleaseSettings.onlineUpdate(file, "3.2.0")
        assertNull(required())
        app.put("appStore", "3.9.0")
        assertNull(required())
        app.put("appStore", "3.10.1")
        assertEquals("3.10.1", required())
        assertNull(ReleaseSettings.onlineUpdate(file, "3.10.0"))
        app.put("onlinePlay", "bad")
        assertNull(required())
    }

    @Test fun aSteamBuildPlaysOnlineOnlyWithABlockItCanRead() {
        fun online(file: JSONObject?, current: String = "3.3.0") = ReleaseSettings.steamOnline(file ?: JSONObject(), current)
        val off = ReleaseSettings.Online.OFF
        assertEquals(off, online(null))
        val steam = JSONObject()
        val file = JSONObject().put("schema", 1)
        assertEquals("no block", off, online(file))
        file.put("steam", steam)
        assertEquals("no floor field", off, online(file))
        steam.put("onlinePlay", JSONObject.NULL)
        assertEquals(ReleaseSettings.Online.OPEN, online(file))
        assertEquals("another schema", off, online(JSONObject(file.toString()).put("schema", 2)))
        steam.put("onlinePlay", "3.3.0")
        assertEquals(ReleaseSettings.Online.OPEN, online(file))
        assertEquals("an update with nothing on Steam to update to", off, online(file, "3.2.9"))
        steam.put("appStore", "3.3.1")
        assertEquals(ReleaseSettings.Online.UPDATE, online(file, "3.2.9"))
        steam.put("onlinePlay", "3.4.0")
        assertEquals("a floor above Steam's newest", off, online(file, "3.3.1"))
        steam.put("onlinePlay", "three")
        assertEquals(off, online(file))
        assertEquals(off, online(file.put("steam", "3.3.0")))
    }

    @Test fun theDesktopNamesSteamItsOsAndItsCpu() {
        assertEquals("Steam macOS arm64", steamPlatform("Mac OS X", "aarch64"))
        assertEquals("Steam Windows x64", steamPlatform("Windows 11", "amd64"))
        assertEquals("Steam Linux x64", steamPlatform("Linux", "amd64"))
        assertEquals("Steam Linux arm64", steamPlatform("Linux", "arm64"))
    }
}
