plugins { id("com.android.library") }
android {
    namespace = "com.throwingwood.renderer"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
dependencies { implementation(project(":engine")) }
