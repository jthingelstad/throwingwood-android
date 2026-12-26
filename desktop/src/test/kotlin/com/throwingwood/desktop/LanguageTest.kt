package com.throwingwood.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.throwingwood.app.*
import com.throwingwood.engine.*
import com.throwingwood.input.Gamepads
import com.throwingwood.pitch.Endpoints
import com.throwingwood.pitch.Refusal
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.net.InetAddress
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class,ExperimentalComposeUiApi::class)
class LanguageTest {
    @Test fun orderedDeviceListAndFallbacks() {
        assertEquals("es",LanguagePreference.resolve(listOf("it","es-MX","de")))
        assertEquals("es",LanguagePreference.resolve(listOf("es-ES")))
        assertEquals("es",LanguagePreference.resolve(listOf("ES_419","en-GB")))
        assertEquals("es",Preferences.of(obj("guestLanguage" to "es")).guestLanguage)
        for(language in LanguagePreference.choices)assertEquals("Español",Messages(language)("language.es"))
        assertEquals("sv",LanguagePreference.resolve(listOf("it-CH","sv-FI","de")))
        assertEquals("de",LanguagePreference.resolve(listOf("DE_at","sv-SE")))
        assertEquals("en",LanguagePreference.resolve(listOf("en-AU","de")))
        assertEquals("en",LanguagePreference.resolve(listOf("fi","it")))
        assertEquals("en",LanguagePreference.resolve(emptyList()))
        assertNull(Preferences.of(obj("guestLanguage" to "xx")).guestLanguage)
        assertFalse(Preferences().json().has("guestLanguage"))
        assertEquals("Spiel mit mir Kubb auf {name}.",Messages("de")("sharePitch.message","name" to "{name}"))
    }

    @Test fun danishFrenchAndDutchAreSpoken() {
        assertEquals(listOf("en","sv","de","es","da","fr","nl"),LanguagePreference.choices)
        assertEquals("da",LanguagePreference.resolve(listOf("da-DK","sv-SE")))
        assertEquals("fr",LanguagePreference.resolve(listOf("fr-CA")))
        assertEquals("nl",LanguagePreference.resolve(listOf("nl-BE")))
        assertEquals(listOf("Indstillinger","Réglages","Instellingen"),listOf("da","fr","nl").map { Phrases(it)("Settings") })
        assertEquals("Nederlands",Messages("da")("language.nl"))
    }

    @Test fun desktopPreferenceBridgeReturnsSupportedFallback() = SwingUtilities.invokeAndWait {
        Gamepads().use { pads ->
            val locales=pads.preferredLanguages()?.toList().orEmpty()
            assertTrue(locales.none { it.isBlank() })
            assertTrue(LanguagePreference.resolve(locales) in LanguagePreference.choices)
        }
    }

    @Test fun guestSettingsSurviveRestartAndSignedOutAutomaticRemovesTheChoice() = SwingUtilities.invokeAndWait {
        val dir=Files.createTempDirectory("language").toFile()
        try {
            Game(dir).use { g ->
                g.language.choose("es",g::persist)
                assertEquals("es",g.language.effective)
            }
            Game(dir).use { g ->
                assertEquals("es",g.language.choice)
                g.push(Page.SETTINGS)
                val scene=ImageComposeScene(860,580,Density(1f)) { DesktopUI(g) }
                var time=System.nanoTime()
                fun picture(name:String,window:ImageComposeScene=scene) {
                    repeat(4) { i ->
                        time+=100_000_000
                        window.render(time).use { image ->
                            if(i==3) File("build/review/language","$name.png").apply {
                                parentFile.mkdirs()
                                writeBytes(image.encodeToData()!!.bytes)
                            }
                        }
                    }
                }
                try {
                    picture("spanish")
                    val narrow=ImageComposeScene(360,780,Density(1f)) { DesktopUI(g) }
                    try {
                        picture("spanish-narrow",narrow)
                        g.home()
                        g.push(Page.SETUP)
                        picture("spanish-setup",narrow)
                        g.home()
                        g.push(Page.SETTINGS)
                    } finally {narrow.close()}
                    g.language.choose("sv",g::persist)
                    picture("swedish")
                    g.language.choose("de",g::persist)
                    picture("german")
                    g.home()
                    picture("german-play")
                    g.push(Page.SETUP)
                    picture("german-setup")
                    g.chooseScene {}
                    picture("german-scenes")
                    g.home()
                    g.push(Page.GUIDE)
                    picture("german-guide")
                    g.home()
                    g.practice()
                    assertEquals(Page.BOARD,g.page)
                    picture("german-practice")
                    g.language.choose("sv",g::persist)
                    picture("swedish-practice")
                    g.language.choose("es",g::persist)
                    picture("spanish-practice")
                    g.home()
                    picture("spanish-play")
                    g.push(Page.GUIDE)
                    picture("spanish-guide")
                    for(code in listOf("da","fr","nl")) {
                        g.language.choose(code,g::persist)
                        g.home()
                        picture("$code-play")
                        g.push(Page.SETTINGS)
                        val phone=ImageComposeScene(360,1500,Density(1f)) { DesktopUI(g) }
                        try { picture("$code-settings",phone) } finally { phone.close() }
                        g.push(Page.TRANSLATION)
                        picture("$code-wrong")
                        g.home()
                        g.practice()
                        picture("$code-practice")
                    }
                    g.home()
                    g.language.choose(null,g::persist)
                } finally { scene.close() }
            }
            Game(dir).use { assertNull(it.language.choice) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun realAccountTransportVerifiesOwnerAndReturnsToGuestOnSignOut() {
        val dir=Files.createTempDirectory("preferences").toFile()
        val server=MockWebServer()
        val writes=mutableListOf<JSONObject>()
        server.dispatcher=object:Dispatcher() {
            override fun dispatch(request:RecordedRequest):MockResponse {
                val res=MockResponse()
                val player=obj("id" to "first","language" to "de","deviceLanguage" to "en")
                val answer=when(request.path) {
                    "/api/account/verify" -> {
                        res.addHeader("Set-Cookie","tw_session=first; Path=/; HttpOnly")
                        obj("account" to player)
                    }
                    "/api/account/language" -> {
                        if(request.method!="PUT" || request.getHeader("Cookie")!="tw_session=first")
                            return res.setResponseCode(400)
                        val body=JSONObject(request.body.readUtf8())
                        writes+=body
                        obj("account" to player.put("language",body.opt("language")))
                    }
                    "/api/account/signout" -> obj()
                    else -> return res.setResponseCode(404)
                }
                return res.setBody(answer.toString())
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"),0)
        try {
            val site="http://127.0.0.1:${server.port}"
            val endpoints=Endpoints(site,site.replace("http","ws"),site,true)
            runBlocking(Dispatchers.Main) {
                Game(dir,endpoints,true).use { g ->
                    g.language.deviceChanged(listOf("es-MX"))
                    g.language.choose("en") { g.persist() }
                    val login=assertNotNull(g.login)
                    g.setAccount(login.verify("player@example.test","123456"))
                    assertEquals("de",g.language.effective)
                    g.language.choose("sv") { fail() }
                    withTimeout(5000) { while(g.language.saving)delay(10) }
                    assertFalse(g.language.failed)
                    assertEquals("first",writes.single().str("account"))
                    assertEquals("sv",writes.single().str("language"))
                    assertEquals("es",writes.single().str("deviceLanguage"))
                    g.language.choose("es") { fail() }
                    withTimeout(5000) { while(g.language.saving)delay(10) }
                    assertFalse(g.language.failed)
                    assertEquals("es",writes.last().str("language"))
                    assertEquals("es",g.language.choice)
                    g.language.deviceChanged(listOf("en-GB"))
                    assertEquals("es",g.language.effective)
                    g.persist()
                    login.signOut()
                    g.setAccount(null)
                    assertEquals("en",g.language.choice)
                }
                Game(dir).use { assertEquals("en",it.language.choice) }
            }
        } finally { server.shutdown();dir.deleteRecursively() }
    }

    @Test fun spanishAutomaticAndExplicitPreferencesStayWithTheirAccount()=runTest {
        val writes=mutableListOf<JSONObject>()
        val p=LanguagePreference(this,{ body ->
            writes+=body
            obj("id" to body.str("account"),"deviceLanguage" to body.str("deviceLanguage"))
        },{ fail(it.message) })
        p.restoreGuest("de")
        p.deviceChanged(listOf("es-ES"))
        p.load(obj("id" to "a","deviceLanguage" to "sv"))
        advanceUntilIdle()
        assertEquals("es",p.effective)
        assertEquals("es",writes.single().str("deviceLanguage"))
        assertFalse(writes.single().has("language"))
        p.load(obj("id" to "b","language" to "es"))
        p.deviceChanged(listOf("sv-SE"))
        advanceUntilIdle()
        assertEquals("es",p.effective)
        assertEquals(1,writes.size)
        p.load(null)
        assertEquals("de",p.effective)
    }

    @Test fun accountFollowsDeviceOnlyInAutomaticAndNeverUsesTheGuestChoice()=runTest {
        val requests=mutableListOf<JSONObject>()
        val p=LanguagePreference(this,{ body ->
            requests+=body
            obj("id" to body.str("account"),"language" to body.opt("language"),
                "deviceLanguage" to body.str("deviceLanguage"))
        },{ fail(it.message) })
        p.deviceChanged(listOf("de-DE"))
        p.choose("sv") {}
        p.load(obj("id" to "a","deviceLanguage" to "de"))
        assertNull(p.choice)
        assertEquals("de",p.effective)
        p.deviceChanged(listOf("it","en-GB"))
        advanceUntilIdle()
        assertEquals("a",requests.single().str("account"))
        assertEquals("en",requests.single().str("deviceLanguage"))
        assertFalse(requests.single().has("language"))
        p.choose("sv") { fail("must not store an account choice locally") }
        assertEquals("sv",p.effective)
        assertTrue(p.saving)
        p.choose("de") { fail() }
        advanceUntilIdle()
        assertFalse(p.failed)
        assertEquals("sv",requests.last().str("language"))
        p.deviceChanged(listOf("de"))
        advanceUntilIdle()
        assertEquals("sv",p.effective)
        assertEquals(2,requests.size)
        p.choose(null) { fail() }
        advanceUntilIdle()
        assertEquals(3,requests.size)
        assertTrue(requests.last().has("language") && requests.last().isNull("language"))
        assertEquals("de",requests.last().str("deviceLanguage"))
        assertEquals("de",p.effective)
        p.load(obj("id" to "a","language" to "en"))
        assertEquals("en",p.effective)
        p.load(null)
        assertEquals("sv",p.effective)
    }

    @Test fun oldReadsAndLateWritesCannotReplaceAnotherAccount()=runTest {
        val answer=CompletableDeferred<JSONObject>()
        val p=LanguagePreference(this,{ answer.await() },{ fail() })
        p.restoreGuest("de")
        p.load(obj("id" to "a","language" to "en"))
        val stale=p.beginRead()
        p.choose("sv") { fail() }
        runCurrent()
        p.load(obj("id" to "a","language" to "de"),stale)
        assertEquals("sv",p.effective)
        p.load(null)
        assertEquals("de",p.effective)
        p.load(obj("id" to "b","language" to "en"))
        answer.complete(obj("id" to "a","language" to "sv"))
        advanceUntilIdle()
        assertEquals("en",p.effective)
        assertFalse(p.saving || p.failed)
        val previous=p.beginRead()
        val latest=p.beginRead()
        p.load(obj("id" to "b","language" to "de"),previous)
        assertEquals("en",p.effective)
        p.load(obj("id" to "b","language" to "sv"),latest)
        assertEquals("sv",p.effective)
    }

    @Test fun automaticRetriesOnlyWhenARefreshStillShowsTheWrongDeviceLanguage()=runTest {
        var requests=0
        val p=LanguagePreference(this,{ body ->
            requests++
            assertFalse(body.has("language"))
            if(requests==1)throw java.io.IOException("offline")
            obj("id" to "a","deviceLanguage" to "de")
        },{})
        val stale=obj("id" to "a","deviceLanguage" to "sv")
        p.deviceChanged(listOf("de"))
        p.load(stale)
        advanceUntilIdle()
        assertEquals(1,requests)
        assertFalse(p.failed)
        p.load(stale,p.beginRead())
        advanceUntilIdle()
        assertEquals(2,requests)
        p.load(obj("id" to "a","deviceLanguage" to "de"),p.beginRead())
        advanceUntilIdle()
        assertEquals(2,requests)
    }

    @Test fun oldDeviceReportCannotReplaceANewerRead()=runTest {
        val late=CompletableDeferred<JSONObject>()
        var requests=0
        val p=LanguagePreference(this,{ requests++; late.await() },{ fail() })
        p.deviceChanged(listOf("de"))
        p.load(obj("id" to "a","deviceLanguage" to "sv"))
        runCurrent()
        p.load(obj("id" to "a","deviceLanguage" to "de","language" to "en"),p.beginRead())
        late.complete(obj("id" to "a","deviceLanguage" to "de","language" to "sv"))
        advanceUntilIdle()
        assertEquals("en",p.choice)
        assertEquals(1,requests)
    }

    @Test fun unsupportedServerDoesNotBlockLoginAndManualFailuresRollBack()=runTest {
        val p=LanguagePreference(this,{ throw Refusal(404,obj()) },{})
        p.deviceChanged(listOf("de"))
        p.load(obj("id" to "a"))
        advanceUntilIdle()
        assertEquals("de",p.effective)
        assertFalse(p.failed || p.saving)
        p.choose("sv") { fail() }
        assertEquals("SLÄPP",Messages(p.effective)("timedHand.release"))
        advanceUntilIdle()
        assertTrue(p.failed)
        assertEquals("de",p.effective)
        val wrong=LanguagePreference(this,{ obj("id" to "b","language" to "sv") },{})
        wrong.load(obj("id" to "a","language" to "en"))
        wrong.choose("sv") { fail() }
        advanceUntilIdle()
        assertTrue(wrong.failed)
        assertEquals("en",wrong.effective)
    }
}
