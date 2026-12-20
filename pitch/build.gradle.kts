plugins { id("com.android.library"); kotlin("multiplatform") }
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            // The OS secret store (Keychain, Credential Manager, Secret Service) without native code of our own.
            dependencies { implementation("net.java.dev.jna:jna:5.19.1") }
        }
        commonMain.dependencies {
            implementation(project(":engine"))
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
    }
}
android {
    namespace = "com.throwingwood.pitch"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
