package com.throwingwood.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File

/**
 * The depot's `licenses/` folder (desktop/build.gradle.kts packageAppImage): beside the
 * launcher, so above the folder holding the game's jars by one level on Windows (app/),
 * two on Linux (lib/app/) and three on macOS (the .app's Contents/app/). Null when this
 * run is not a packaged image.
 */
fun licensesFolder(jars:File?=jarFolder()):File? =
    generateSequence(jars) { it.parentFile }.take(5)
        .map { File(it,"licenses") }
        .firstOrNull { File(it,"third-party-notices.txt").isFile }

/** The notices as the depot holds them: every bundled library's, then SDL3's (staged from its own build). */
fun desktopNotices(folder:File?=licensesFolder()):String? {
    val dir=folder ?: return null
    return listOf("third-party-notices.txt","SDL3.txt").map { File(dir,it) }.filter { it.isFile }
        .joinToString("\n\n") { f-> if(f.name=="SDL3.txt") "== SDL3 ===\n\n"+f.readText() else f.readText() }
}

private fun jarFolder():File? = runCatching {
    File(Game::class.java.protectionDomain.codeSource.location.toURI()).parentFile
}.getOrNull()

@Composable fun notices():String? = remember { desktopNotices() }
