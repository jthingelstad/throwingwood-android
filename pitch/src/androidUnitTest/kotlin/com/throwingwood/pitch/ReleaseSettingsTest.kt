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
}
