package com.throwingwood.desktop

/** Drives the scripted Steam client (desktop/src/test/cpp/steam_stub.c). One per JVM. */
internal object SteamStub {
    val bridge=checkNotNull(SteamBridge.load("steamstub")) { "no steamstub library" }
    external fun reset(running:Boolean,relaunches:Boolean=false)
    external fun started():Int
    external fun pumps():Int
}
