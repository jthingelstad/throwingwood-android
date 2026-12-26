// The Android plugin and Android lint bring these to the build. The app and the desktop game carry
// none of them. Newer than those tools ask for, for GitHub's dependency alerts: drop a line once
// they ask for as much themselves.
buildscript {
    val buildToolFixes by extra(listOf(
        "org.bouncycastle:bcprov-jdk18on:1.85.2",
        "org.bouncycastle:bcpkix-jdk18on:1.85",
        "org.bouncycastle:bcutil-jdk18on:1.85",
        "com.google.guava:guava:33.7.2-jre",
        "org.bitbucket.b_c:jose4j:0.9.6",
        "org.jdom:jdom2:2.0.6.1",
        "org.apache.commons:commons-lang3:3.18.0",
        "org.apache.httpcomponents:httpclient:4.5.14",
    ))
    dependencies { constraints { buildToolFixes.forEach { classpath(it) } } }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val buildToolFixes: List<String> by extra
subprojects {
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        val lintTool = this
        buildToolFixes.forEach { project.dependencies.constraints.add(lintTool.name, it) }
    }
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
