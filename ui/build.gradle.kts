plugins {
    id("com.android.library")
    kotlin("multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.throwingwood.ui"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    // Keep the pinned fonts and art at the paths in the vendor inventory.
    sourceSets.getByName("main").res.srcDir("../app/src/main/res")
}
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
            api(project(":renderer"))
            api(project(":pitch"))
            api(project(":input"))
        }
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            dependencies {
                api("org.jetbrains.compose.material3:material3-desktop:1.9.0")
                implementation("com.google.zxing:core:3.5.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
            }
        }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    implementation("androidx.vectordrawable:vectordrawable-animated:1.2.0")
    implementation("com.github.penfeizhou.android.animation:apng:3.0.5")
}
