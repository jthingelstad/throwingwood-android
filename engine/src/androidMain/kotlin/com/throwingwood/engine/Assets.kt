package com.throwingwood.engine

import android.content.res.AssetManager

fun Engine(assets: AssetManager, appVersion: String = "3.2.0") =
    Engine("android $appVersion") { assets.open("Engine/$it").use { stream -> stream.readBytes() } }
