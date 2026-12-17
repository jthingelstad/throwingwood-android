plugins { id("com.android.library") }
android {
    namespace = "com.throwingwood.engine"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
android {
    ndkVersion = "30.0.16248370"
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
}
dependencies {
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
android { testBuildType = providers.gradleProperty("engineTestType").getOrElse("debug") }
