plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.multiplatform) }
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        androidInstrumentedTest { kotlin.srcDir("src/golden/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            resources.srcDir("src/main/assets")
            dependencies { api(libs.json) }
        }
        named("desktopTest") {
            kotlin.srcDir("src/golden/kotlin")
            resources.srcDir("src/androidTest/assets")
            dependencies { implementation(libs.junit) }
        }
    }
}
android {
    namespace = "com.throwingwood.engine"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
android {
    ndkVersion = "30.0.16248370"
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // AGP otherwise looks up the NDK during configuration, even for plain JVM
    // tests. Without an SDK only the host tasks can run. Android compilation
    // still requires the SDK and always builds its JNI library when configured.
    val sdkConfigured = providers.environmentVariable("ANDROID_HOME").isPresent ||
        providers.environmentVariable("ANDROID_SDK_ROOT").isPresent ||
        rootProject.file("local.properties").isFile
    if (sdkConfigured) externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
}
dependencies {
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
android { testBuildType = providers.gradleProperty("engineTestType").getOrElse("debug") }

val nativeDir = layout.buildDirectory.dir("desktop").get().asFile
val configureDesktopLibrary by tasks.registering(Exec::class) {
    commandLine("cmake", "-S", "src/main/cpp", "-B", nativeDir, "-G", "Ninja",
        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_C_COMPILER=clang")
}
val buildDesktopLibrary by tasks.registering(Exec::class) {
    inputs.dir("src/main/cpp")
    outputs.file(nativeDir.resolve(System.mapLibraryName("kubb")))
    dependsOn(configureDesktopLibrary)
    commandLine("cmake", "--build", nativeDir)
}
tasks.named<Test>("desktopTest") {
    if (System.getProperty("os.name").startsWith("Mac")) environment("LC_ALL", "de_DE.UTF-8")
    dependsOn(buildDesktopLibrary)
    // the newest engine's goldens and the older ones' (OlderGoldenTest) side by side
    maxParallelForks = 2
    inputs.file(nativeDir.resolve(System.mapLibraryName("kubb")))
    systemProperty("java.library.path", nativeDir)
    // -PgoldenShard=k/n plays every n-th golden match from the k-th (CI's shards)
    providers.gradleProperty("goldenShard").orNull?.let {
        systemProperty("golden.shard", it)
        inputs.property("goldenShard", it)
    }
}

// Embed Android's app version in the desktop library for the UI, transport and Lua.
val desktopVersion = rootProject.extra["desktopVersion"] as String
val versionResource = tasks.register("versionResource") {
    val dir = layout.buildDirectory.dir("generated/desktopVersion")
    val version = desktopVersion // the action reads this, never the script (configuration cache)
    inputs.property("version", version)
    outputs.dir(dir)
    doLast {
        val file = dir.get().file("throwingwood-version.txt").asFile
        file.parentFile.mkdirs()
        file.writeText(version)
    }
}
kotlin.sourceSets.named("desktopMain") { resources.srcDir(versionResource) }
