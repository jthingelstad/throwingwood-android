plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// A compiler warning fails the build, in every module and its tests.
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions.allWarningsAsErrors.set(true)
    }
}

val appVersion = Regex("""versionName = "([^"]+)"""").find(rootProject.file("app/build.gradle.kts").readText())
    ?.groupValues?.get(1) ?: error("no versionName in app/build.gradle.kts")
extra["desktopVersion"] = appVersion
