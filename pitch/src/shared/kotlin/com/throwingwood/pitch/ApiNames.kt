package com.throwingwood.pitch

/**
 * The names this app gives the api (the contract's words.json `api`; API.md "Devices").
 * ApiContractTest holds them to it.
 */
object ApiNames {
    /** A push device's `platform` (Android only: the desktop registers no device). */
    const val ANDROID_DEVICE="android"
    /** An error report's `client`, the api's front: Android's ... */
    const val ANDROID_CLIENT="android"
    /** ... and a Steam build's, which sends it as its `os` too. */
    const val STEAM_CLIENT="steam"
}
