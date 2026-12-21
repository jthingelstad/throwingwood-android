plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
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
                api(libs.compose.desktop.material3)
                implementation(libs.zxing.core)
                implementation(libs.coroutines.swing)
            }
        }
    }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.firebase.messaging)
    implementation(libs.vectordrawable.animated)
    implementation(libs.apng)
}
