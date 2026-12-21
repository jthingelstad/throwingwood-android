package com.throwingwood.desktop

import com.throwingwood.app.GameCore
import com.throwingwood.engine.desktopVersion
import com.throwingwood.pitch.ReleaseSettings
import com.throwingwood.pitch.ReleaseSettings.Online
import org.json.JSONObject
import kotlin.test.*

/**
 * A production Steam build against the web's real versions.json. `versions-steam.json` is
 * the file `Endpoints.production` reads (throwingwood.com/versions.json), recorded on
 * 2026-12-21 after throwingwood-web e7c02590 gave it the `steam` block (a read; no test
 * reaches the live site). Re-record it when the web changes the block.
 */
class SteamFloorTest {
    private val file = JSONObject(javaClass.getResource("/versions-steam.json")!!.readText())

    @Test fun theBlockIsTheOneTheDesktopReads() {
        assertEquals(1, file.opt("schema"))
        val steam = assertNotNull(file.optJSONObject("steam"), "the web's file has no steam block")
        assertEquals(setOf("appStore", "onlinePlay", "supported"), steam.keys().asSequence().toSet())
        for (key in listOf("appStore", "onlinePlay")) assertTrue(steam.opt(key) is String, "$key is a version")
    }

    @Test fun thisBuildComesOnline() {
        assertEquals(Online.OPEN, ReleaseSettings.steamOnline(file, desktopVersion), "Steam $desktopVersion")
        assertTrue(ReleaseSettings.social(file, "pitches"), "social.pitches")
        assertNull(GameCore.refusal(ReleaseSettings.steamOnline(file, desktopVersion), ReleaseSettings.social(file, "pitches")))
    }

    @Test fun aBuildBelowTheFloorIsAskedToUpdate() {
        val older = ReleaseSettings.steamOnline(file, "3.2.9")
        assertEquals(Online.UPDATE, older)
        assertEquals("Update to play online.", GameCore.refusal(older, true))
    }

    @Test fun theFileWithoutItsBlockKeepsABuildOffline() {
        val before = JSONObject(file.toString()).apply { remove("steam") }
        assertEquals(Online.OFF, ReleaseSettings.steamOnline(before, desktopVersion))
        assertEquals(GameCore.UNAVAILABLE, GameCore.refusal(Online.OFF, true))
    }
}
