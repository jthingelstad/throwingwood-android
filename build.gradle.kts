plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.2.10" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
    id("com.android.application") version "9.5.3" apply false
    id("com.android.library") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}

val appVersion = Regex("""versionName = "([^"]+)"""").find(rootProject.file("app/build.gradle.kts").readText())
    ?.groupValues?.get(1) ?: error("no versionName in app/build.gradle.kts")
extra["desktopVersion"] = appVersion
