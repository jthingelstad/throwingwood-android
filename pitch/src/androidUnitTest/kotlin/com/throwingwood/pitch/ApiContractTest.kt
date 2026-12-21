package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names this app gives the api against the contract's `api` (API.md "Devices"). */
class ApiContractTest {
    private val api=JSONObject(javaClass.getResource("/words.json")!!.readText()).getJSONObject("api")
    private fun list(key:String)=api.getJSONArray(key).let { a-> (0 until a.length()).map { a.getString(it) } }

    @Test fun androidsDeviceAndFrontAreTheApis() {
        assertTrue(ApiNames.ANDROID_DEVICE in list("devicePlatforms"))
        assertTrue(ApiNames.ANDROID_CLIENT in list("fronts"))
        assertTrue(ErrorReport.CLIENT==ApiNames.ANDROID_CLIENT)
    }

    /** A Steam build's reports name the api's `steam` front, as `client` and `os` (API.md "Errors"). */
    @Test fun steamsFrontIsTheApis() {
        assertTrue(ApiNames.STEAM_CLIENT in list("fronts"))
    }
}
