plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}
android {
    sourceSets.getByName("main").res.setSrcDirs(emptyList<String>())
    namespace = "com.throwingwood.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.throwingwood.app"
        // AndroidX also ships 32-bit libraries. Do not advertise a device ABI
        // unless this APK includes libkubb for it too.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        manifestPlaceholders["launcherName"] = "Throwing Wood"
        manifestPlaceholders["verifyLinks"] = "true"
        buildConfigField("boolean", "BETA", "false")
        versionName = "4.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Debug and self-built APKs sign with this project's own debug key store, outside the
    // repository and shared by its worktrees (-PdebugKeystore=path moves it). Never a
    // release key: Preview and Play come out of Gradle unsigned (docs/PREVIEW.md).
    signingConfigs.getByName("debug") {
        storeFile = file(providers.of(DebugKeystore::class) {
            // a relative -PdebugKeystore is the project root's, as Gradle's own paths are
            parameters.path.set(providers.gradleProperty("debugKeystore").map { rootProject.file(it).path }
                .orElse(System.getProperty("user.home") + "/.android/throwingwood-debug.keystore"))
        }.get())
        storePassword = DebugKeystore.PASSWORD
        keyAlias = DebugKeystore.ALIAS
        keyPassword = DebugKeystore.PASSWORD
    }
    // Android lint, over the app and every module it uses (`./gradlew :app:lintDebug`).
    // Linted together, a module's need for a permission is met by the app's manifest.
    lint {
        checkDependencies = true
        warningsAsErrors = true
        // A new release of somebody else's must not fail our build.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion",
            "OldTargetApi", "ObsoleteLintCustomCheck")
        // Style, not faults.
        disable += listOf("ModifierParameter", "UseKtx")
        // allowBackup=false still lets Android 12+ copy the app's data from phone to phone.
        // Whether it should is a product decision: docs/PORTING.md "Lint and warnings".
        disable += "DataExtractionRules"
    }
    buildFeatures { compose = true; buildConfig = true; resValues = true }
    androidResources { noCompress += "wav" }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        // A standalone APK for GitHub. Keep its package and signing history
        // independent of Play. Only the Play release can enable the beta bonus.
        create("preview") {
            applicationIdSuffix = ".preview"
            matchingFallbacks += "release"
            manifestPlaceholders["launcherName"] = "Throwing Wood Preview"
            // throwingwood.com's assetlinks.json names this package and the
            // Preview key, so invite links open the app (Android 12+).
            manifestPlaceholders["verifyLinks"] = "true"
            isDebuggable = false
        }
        create("selfBuilt") {
            initWith(getByName("preview"))
            applicationIdSuffix = ".selfbuilt"
            manifestPlaceholders["launcherName"] = "Throwing Wood Test"
            // Debug-signed and not in assetlinks.json: never verifies.
            manifestPlaceholders["verifyLinks"] = "false"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            buildConfigField("boolean", "BETA", providers.gradleProperty("playBeta").orNull.toBoolean().toString())
            isMinifyEnabled = false
            // Configure Android client resources only in the opt-in distribution build.
            val names=listOf("google_app_id","google_api_key","project_id","gcm_defaultSenderId")
            val config=names.associateWith { providers.gradleProperty(it).orNull }
            if(config.values.any { it!=null }) config.forEach { (k,v)->resValue("string",k,requireNotNull(v)) }
        }
    }
    // Only dev builds are signed here: a release or Preview signing config would bring a
    // release key into Gradle, and the debug key must never sign one of them.
    for (name in listOf("release", "preview")) check(buildTypes.getByName(name).signingConfig == null) {
        "$name must come out of Gradle unsigned (docs/PREVIEW.md)"
    }
    packaging.resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
}
dependencies {
    implementation(project(":ui"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}
// The open-source notices, an asset of every variant: assets/third-party-notices.txt.
androidComponents.onVariants { variant ->
    val notices = tasks.register<ThirdPartyNotices>(variant.name + "ThirdPartyNotices") {
        product.set("Kubb: Throwing Wood for Android")
        noticesFrom(this, provider { variant.runtimeConfiguration }, "android-classes-jar")
        outputDir.set(layout.buildDirectory.dir("generated/notices/" + variant.name))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(notices, ThirdPartyNotices::outputDir)
}
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
