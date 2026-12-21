plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.multiplatform) }
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            resources.srcDir("src/main/assets")
            resources.srcDir("../app/src/main/res/font")
            dependencies { api(libs.compose.desktop.ui) }
        }
        commonMain.dependencies {
            implementation(project(":engine"))
            implementation(project(":input"))
        }
    }
}
android {
    namespace = "com.throwingwood.renderer"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
