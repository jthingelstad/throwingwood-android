plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.multiplatform) }
android {
    namespace = "com.throwingwood.input"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
        // the web's control map (contract/platforms.json `input`), read by ControlsContractTest
        // as a resource, so a sync that changes it reruns the tests
        named("desktopTest") {
            dependencies { implementation(libs.json) }
            resources.srcDir("../pitch/src/androidUnitTest/resources")
        }
    }
}

val nativeDir = layout.buildDirectory.dir("desktop").get().asFile
val configureGamepads by tasks.registering(Exec::class) {
    commandLine("cmake", "-S", "src/desktopMain/cpp", "-B", nativeDir, "-G", "Ninja",
        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_C_COMPILER=clang")
}
val buildGamepads by tasks.registering(Exec::class) {
    dependsOn(configureGamepads)
    inputs.dir("src/desktopMain/cpp")
    outputs.file(nativeDir.resolve(System.mapLibraryName("gamepads")))
    commandLine("cmake", "--build", nativeDir)
}

val buildVirtualPad by tasks.registering(Exec::class) {
    dependsOn(buildGamepads)
    inputs.dir("src/desktopTest/cpp")
    outputs.file(nativeDir.resolve(System.mapLibraryName("virtualpad")))
    commandLine("cmake", "--build", nativeDir, "--target", "virtualpad")
}
