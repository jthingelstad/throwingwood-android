plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.multiplatform) }
kotlin {
    compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")
    androidTarget()
    jvm("desktop")
    sourceSets {
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            // The OS secret store (Keychain, Credential Manager, Secret Service) without native code of our own.
            dependencies { implementation(libs.jna) }
        }
        commonMain.dependencies {
            implementation(project(":engine"))
            implementation(libs.okhttp)
            implementation(libs.coroutines.core)
        }
    }
}
android {
    namespace = "com.throwingwood.pitch"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.coroutines.test)
}
dependencies {
    implementation(libs.coroutines.android)
    testImplementation(libs.okhttp.mockwebserver)
}
