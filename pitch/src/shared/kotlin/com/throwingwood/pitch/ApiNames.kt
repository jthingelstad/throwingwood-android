package com.throwingwood.pitch

/**
 * The names this app gives the api (the contract's words.json `api`; API.md "Devices").
 * ApiContractTest holds them to it.
 */
object ApiNames {
    /** A push device's `platform` (Android only: the desktop registers no device). */
    const val ANDROID_DEVICE="android"
    /** An error report's `client`, the api's front: Android's is one of the api's fronts ... */
    const val ANDROID_CLIENT="android"
    /** ... a Steam build's is not yet, so the api files it as `other` until it names one. */
    const val STEAM_CLIENT="steam"
}
