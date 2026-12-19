plugins { id("com.android.library"); kotlin("multiplatform") }
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        androidMain { kotlin.srcDir("src/shared/kotlin") }
        named("desktopMain") {
            kotlin.srcDir("src/shared/kotlin")
            resources.srcDir("src/main/assets")
            resources.srcDir("../app/src/main/res/font")
            dependencies { api("org.jetbrains.compose.ui:ui-desktop:1.9.1") }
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
