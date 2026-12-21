package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Steam build's error report against the web's recorded `report-error-steam` exchange
 * (contract/api-exchanges.json): the same fields, `client` "steam", and `os` the computer's.
 */
class SteamErrorReportContractTest {
    private val recorded = JSONObject(javaClass.getResource("/references/api-exchanges.json")!!.readText())
        .getJSONArray("exchanges").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        .single { it.getString("id") == "report-error-steam" }
    private val sent = recorded.getJSONObject("request").getJSONObject("body").getJSONObject("r")

    /**
     * The api's error-report OSes for a computer: the web's `ERROR_OSES` (src/net/errors.js
     * at the pinned web commit) holds `mac`, `windows` and `linux`; the contract does not
     * list them yet, so they are named here. Its `steam` OS is the one this app no longer sends.
     */
    private val computerOses = setOf("mac", "windows", "linux")

    private fun report(os: String) = ErrorReport.make(sent.getString("message"), listOf(sent.getString("stack")),
        sent.getString("version"), sent.getString("build"), sent.getString("engine"), ErrorMode.SOLO,
        client = ApiNames.STEAM_CLIENT, os = steamOs(os))!!.body().getJSONObject("r")

    @Test fun theRecordedSteamReportWithTheRealOs() {
        assertEquals(200, recorded.getJSONObject("response").getInt("status"))
        for ((name, os) in listOf("Mac OS X" to "mac", "Windows 11" to "windows", "Linux" to "linux")) {
            val r = report(name)
            assertEquals(os, r.getString("os"))
            assertTrue(os in computerOses)
            assertEquals("steam", r.getString("client"))
            // every other field as recorded: os is the one difference
            assertEquals(sent.keys().asSequence().toSet(), r.keys().asSequence().toSet())
            for (k in sent.keys().asSequence().toSet() - "os") assertEquals(k, sent.get(k).toString(), r.get(k).toString())
        }
    }

    @Test fun androidsOsIsItsClient() {
        val r = ErrorReport.make("IllegalStateException: x", emptyList(), null, null, null, null)!!.body().getJSONObject("r")
        assertEquals("android", r.getString("client"))
        assertEquals("android", r.getString("os"))
    }
}
