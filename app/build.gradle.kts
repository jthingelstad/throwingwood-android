plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.throwingwood.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.throwingwood.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        buildConfigField("boolean", "BETA", providers.gradleProperty("playBeta").orNull.toBoolean().toString())
        versionName = "3.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true; resValues = true }
    androidResources { noCompress += "wav" }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = false
            // Configure Android client resources only in the opt-in distribution build.
            val names=listOf("google_app_id","google_api_key","project_id","gcm_defaultSenderId")
            val config=names.associateWith { providers.gradleProperty(it).orNull }
            if(config.values.any { it!=null }) config.forEach { (k,v)->resValue("string",k,requireNotNull(v)) }
        }
    }
    packaging.resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
}
dependencies {
    implementation(project(":engine"))
    implementation(project(":renderer"))
    implementation(project(":pitch"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    implementation("androidx.vectordrawable:vectordrawable-animated:1.2.0")
    implementation("com.github.penfeizhou.android.animation:apng:3.0.5")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
