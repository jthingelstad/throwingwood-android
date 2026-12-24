package com.throwingwood.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** The Kotlin side of the Steam bridge against the scripted client: no SDK, no Steam. */
class SteamTest {
    @Test fun aBuildWithoutTheBridgeHasNoSteam() {
        assertNull(SteamBridge.load())
        assertNull(Steam.open(null))
        assertFalse(Steam.relaunches(null,480))
    }

    @Test fun aBrokenBridgeIsLeftOut() {
        val dir=Files.createTempDirectory("steam-broken").toFile()
        val path=System.getProperty("java.library.path")
        try {
            File(dir,System.mapLibraryName("steambroken")).writeText("not a library")
            System.setProperty("java.library.path",path+File.pathSeparator+dir)
            assertNull(SteamBridge.load("steambroken"))
        } finally {
            System.setProperty("java.library.path",path)
            dir.deleteRecursively()
        }
    }

    @Test fun withoutARunningClientTheGameIsThePlainOne() {
        SteamStub.reset(running=false)
        assertNull(Steam.open(SteamStub.bridge))
        assertEquals(0,SteamStub.started())
    }

    @Test fun aRunningClientNamesItsUserAndStopsOnce() {
        SteamStub.reset(running=true)
        val steam=assertNotNull(Steam.open(SteamStub.bridge))
        assertEquals("76561197960287930",steam.user)
        assertEquals("Tall Pine \uD83C\uDF32",steam.name)
        steam.pump()
        assertEquals(1,SteamStub.pumps())
        steam.close()
        steam.close()
        steam.pump()
        assertEquals(0,SteamStub.started())
        assertEquals(1,SteamStub.pumps())
    }

    @Test fun onlyAPackagedAppIdAsksSteamToStartTheGame() {
        SteamStub.reset(running=true,relaunches=true)
        assertNull(Steam.app)
        assertFalse(Steam.relaunches(SteamStub.bridge))
        assertTrue(Steam.relaunches(SteamStub.bridge,480))
    }
}
