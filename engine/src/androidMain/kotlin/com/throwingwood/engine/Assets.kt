package com.throwingwood.engine

import android.content.res.AssetManager

private fun AssetManager.engineFiles(root: String): EngineFiles = { path -> open("$root/$path").use { it.readBytes() } }

/** The newest engine alone, from the app's assets. */
fun Engine(assets: AssetManager, appVersion: String = "4.0.0") = Engine("android $appVersion", assets.engineFiles("Engine"))

/** Every engine the app carries: `Engine/`, and `Engines/<mm>/` for each one [Supported.older] names. */
fun EngineCatalog(assets: AssetManager, appVersion: String) = EngineCatalog("android $appVersion",
    assets.engineFiles("Engine"), Supported.older.associateWith { assets.engineFiles("Engines/$it") })
