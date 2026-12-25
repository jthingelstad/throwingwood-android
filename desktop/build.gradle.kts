import org.gradle.process.ProcessForkOptions
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    application
}
kotlin { jvmToolchain(21) }
val host = System.getProperty("os.name").lowercase()
val os = when {
    host.startsWith("mac") -> "macos"
    host.startsWith("windows") -> "windows"
    else -> "linux"
}
val arch = if (System.getProperty("os.arch") in setOf("arm64","aarch64")) "arm64" else "x64"
dependencies {
    implementation(project(":ui"))
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$os-$arch:${libs.versions.compose.multiplatform.get()}")
    implementation(libs.coroutines.swing)
    testImplementation(kotlin("test"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.zxing.core)
    testImplementation(libs.coroutines.test)
}
application { mainClass.set("com.throwingwood.desktop.MainKt") }
// The web's contract files as scripts/vendor.py installs them (pitch-transition.json and the rest)
// The two original hand captures also live in desktop/src/test/resources.
tasks.processTestResources {
    from("../pitch/src/androidUnitTest/resources/references") {
        exclude("baseball-hand.json", "baseball-hand-4.1.json")
    }
}
// The web's chip pictures as scripts/vendor.py installs them for the Android app, with their license.
tasks.processResources { from("../app/src/main/assets") { include("chip*.png", "emotes.png", "modes/*.webp", "LICENSE-web") } }
val libraries = files(project(":engine").layout.buildDirectory.dir("desktop"),
    project(":input").layout.buildDirectory.dir("desktop"))
// Windows finds a JNI library's own dependencies (SDL3.dll) on PATH, not
// beside the library, so the native directories go on PATH there too.
fun ProcessForkOptions.nativeLibraries() {
    if (os != "windows") return
    val key = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
    environment(key, libraries.asPath + File.pathSeparator + (environment[key] ?: ""))
}
// The Steam bridge (docs/STEAM.md "Build the bridge"): the tests' stub always builds, the
// real one only where -PsteamworksSdk or STEAMWORKS_SDK names the unpacked SDK.
val steamworksSdk = providers.gradleProperty("steamworksSdk").orElse(providers.environmentVariable("STEAMWORKS_SDK"))
    .orNull?.takeIf { it.isNotBlank() }
val steamAppId = providers.gradleProperty("steamAppId").orNull
val steamBuild = layout.buildDirectory.dir("steam").get().asFile
val steamBridge = File(steamBuild, "native")
val configureSteam = tasks.register<Exec>("configureSteam") {
    commandLine("cmake", "-S", "src/main/cpp", "-B", steamBuild, "-G", "Ninja", "-DCMAKE_BUILD_TYPE=Release",
        "-DCMAKE_C_COMPILER=clang", "-DCMAKE_CXX_COMPILER=clang++", "-DSTEAMWORKS_SDK=" + steamworksSdk.orEmpty().replace('\\', '/'))
}
val buildSteamStub = tasks.register<Exec>("buildSteamStub") {
    dependsOn(configureSteam)
    inputs.dir("src/main/cpp")
    inputs.dir("src/test/cpp")
    outputs.file(File(steamBuild, "stub/" + System.mapLibraryName("steamstub")))
    commandLine("cmake", "--build", steamBuild, "--target", "steamstub")
}
val buildSteamBridge = if (steamworksSdk == null) null else tasks.register<Exec>("buildSteamBridge") {
    dependsOn(configureSteam)
    mustRunAfter(buildSteamStub)
    inputs.dir("src/main/cpp")
    inputs.property("sdk", steamworksSdk)
    outputs.dir(steamBridge)
    commandLine("cmake", "--build", steamBuild, "--target", "steambridge")
}
tasks.assemble {
    buildSteamBridge?.let { dependsOn(it) }
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
}
tasks.named<JavaExec>("run") {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    buildSteamBridge?.let { dependsOn(it) }
    systemProperty("java.library.path", libraries.asPath + if (buildSteamBridge != null) File.pathSeparator + steamBridge else "")
    nativeLibraries()
}
tasks.test {
    // Test classes side by side, a core left for the machine: two forks on CI's Macs, three elsewhere.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 3)
    // ApiExchangesTest reads every module's main sources for the api routes the app sends
    inputs.files(listOf("pitch", "ui", "desktop", "app").map { m ->
        rootProject.fileTree(m) { include("src/*/kotlin/**/*.kt"); exclude("src/*Test/**", "src/test/**") }
    }).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("apiSources")
    dependsOn(":input:buildVirtualPad")
    inputs.file(project(":engine").layout.buildDirectory.file("desktop/"+System.mapLibraryName("kubb")))
    for (lib in listOf("gamepads","virtualpad"))
        inputs.file(project(":input").layout.buildDirectory.file("desktop/"+System.mapLibraryName(lib)))
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    // The stub alone, never the real bridge: no test reaches a Steam client.
    dependsOn(buildSteamStub)
    inputs.files(buildSteamStub.map { it.outputs.files })
    systemProperty("java.library.path", libraries.asPath + File.pathSeparator + File(steamBuild, "stub"))
    // Games under test keep keys in their temporary folders, never in the player's store.
    systemProperty("throwingwood.keyring", "off")
    nativeLibraries()
}

// The real app with no window, played by hand from a terminal (Live.kt).
tasks.register<JavaExec>("live") {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildVirtualPad", "testClasses")
    mainClass.set("com.throwingwood.desktop.LiveKt")
    classpath = sourceSets.test.get().runtimeClasspath
    args(providers.gradleProperty("dir").getOrElse("build/live"), providers.gradleProperty("size").getOrElse("1280x800"),
        providers.gradleProperty("scale").getOrElse("1"), providers.gradleProperty("local").map { "local=$it" }.getOrElse(""))
    systemProperty("java.library.path", libraries.asPath)
    systemProperty("throwingwood.keyring", "off")
    nativeLibraries()
    // it plays from a copy, so a build beside it does not take its classes away
    val copy = File(providers.gradleProperty("dir").getOrElse("build/live"), "classes").absoluteFile
    val home = rootDir.path
    doFirst {
        copy.deleteRecursively()
        setClasspath(objects.fileCollection().from(classpath.files.filter { it.exists() }.mapIndexed { i, it ->
            if (it.path.startsWith(home)) it.copyRecursively(File(copy, "$i-${it.name}")).let { _ -> File(copy, "$i-${it.name}") } else it
        }))
    }
}

// The packaged app: a self-contained app image per OS, what a Steam depot holds
// (docs/DESKTOP.md "The packaged app", docs/STEAM.md "The depots").
// ./gradlew :desktop:packageAppImage writes desktop/build/depot/<os>/.

// The game's version is Android's versionName, kept in one place.
val appVersion = rootProject.extra["desktopVersion"] as String
// The runtime's modules: what jdeps finds in the app's jars (packageAppImage fails
// if it finds one not listed), and jdk.crypto.ec, the SunEC provider TLS needs,
// which jdeps cannot see because it is a service.
val runtimeModules = listOf("java.base", "java.desktop", "java.instrument", "java.logging",
    "jdk.unsupported", "jdk.crypto.ec")
val appName = "Throwing Wood"
val packageDir = layout.buildDirectory.dir("package")
val depotDir = layout.buildDirectory.dir("depot/$os")
fun jdkTool(name: String) = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
    .get().metadata.installationPath.file("bin/" + name + if (os == "windows") ".exe" else "").asFile.path

// The self-check's golden hashes: m01's start and first throw from the vendored fixture.
val selfCheckFixture = tasks.register("selfCheckFixture") {
    val fixtures = project(":engine").fileTree("src/androidTest/assets") {
        include("hashes.json", "older/*/hashes.json")
    }
    val out = layout.buildDirectory.dir("generated/selfcheck")
    inputs.files(fixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(out)
    doLast {
        val cases = fixtures.files.sortedBy { it.path }.associate { fixture ->
            val golden = groovy.json.JsonSlurper().parse(fixture) as Map<*, *>
            val m01 = (golden["matches"] as List<*>).first() as Map<*, *>
            check(m01["name"] == "m01-grass-off-A")
            val first = ((m01["actions"] as List<*>).first() as Map<*, *>)["hash"]
            golden["version"].toString().substringBeforeLast(".") to
                mapOf("version" to golden["version"], "start" to m01["start"], "first" to first)
        }
        check(cases.size == fixtures.files.size)
        val file = out.get().file("selfcheck.json").asFile
        file.parentFile.mkdirs()
        file.writeText(groovy.json.JsonOutput.toJson(cases) + "\n")
    }
}
sourceSets.main { resources.srcDir(selfCheckFixture) }

// The icon from the Android launcher art (a 1024 px king), as each OS wants it.
val appIcon = tasks.register("appIcon") {
    val art = rootProject.file("app/src/main/res/drawable-nodpi/king.png")
    val out = packageDir.get().file("icon." + mapOf("macos" to "icns", "windows" to "ico").getOrDefault(os, "png")).asFile
    inputs.file(art)
    outputs.file(out)
    doLast { writeIcon(art, out) }
}

// kubb, gamepads and SDL3, made to load from their own folder.
val stageNatives = tasks.register<Exec>("stageNatives") {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    val out = packageDir.map { it.dir("native") }
    val licenses = packageDir.map { it.dir("sdl-license") }
    inputs.file(project(":engine").layout.buildDirectory.file("desktop/" + System.mapLibraryName("kubb")))
    inputs.file(project(":input").layout.buildDirectory.file("desktop/" + System.mapLibraryName("gamepads")))
    inputs.file(rootProject.file("scripts/stage-desktop-natives"))
    outputs.dirs(out, licenses)
    commandLine(if (os == "windows") "python" else "python3", rootProject.file("scripts/stage-desktop-natives"),
        out.get().asFile, licenses.get().asFile)
    // Valve's library beside ours, in an image built with the SDK only.
    if (buildSteamBridge != null) {
        dependsOn(buildSteamBridge)
        inputs.dir(steamBridge)
        args(steamBridge)
    }
}

val packageInput = tasks.register<Sync>("packageInput") {
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    from(stageNatives.map { it.outputs.files.first() }) { into("native") }
    into(packageDir.map { it.dir("input") })
}

// The open-source notices, in the depot's licenses folder.
val thirdPartyNotices = tasks.register<ThirdPartyNotices>("thirdPartyNotices") {
    product.set("Kubb: Throwing Wood, Steam " + mapOf("macos" to "macOS", "windows" to "Windows", "linux" to "Linux").getValue(os) + " " + arch)
    noticesFrom(this, configurations.named("runtimeClasspath"), null)
    outputDir.set(packageDir.map { it.dir("notices") })
}

val packageAppImage = tasks.register<Exec>("packageAppImage") {
    group = "distribution"
    description = "Builds the self-contained app image Steam installs, in build/depot/<os>."
    dependsOn(packageInput, appIcon, stageNatives)
    inputs.files(thirdPartyNotices)
    val input = packageDir.get().dir("input").asFile
    val out = packageDir.get().dir("jpackage").asFile
    val depot = depotDir.get().asFile
    inputs.dir(input)
    inputs.files(appIcon, rootProject.file("desktop/steam/game_actions.vdf"))
    inputs.property("steamAppId", steamAppId.orEmpty())
    outputs.dir(depot)
    executable(jdkTool("jpackage"))
    args("--type", "app-image", "--name", appName, "--app-version", appVersion.substringBefore('-'),
        "--description", "Kubb: Throwing Wood", "--dest", out,
        "--input", input, "--main-jar", tasks.jar.get().archiveFileName.get(),
        "--main-class", application.mainClass.get(),
        "--add-modules", runtimeModules.joinToString(","),
        "--java-options", "-Djava.library.path=\$APPDIR/native",
        "--icon", appIcon.get().outputs.files.singleFile)
    if (steamAppId != null) {
        require(steamAppId.toIntOrNull()?.let { it > 0 } == true) { "steamAppId is a number, not $steamAppId" }
        args("--java-options", "-Dthrowingwood.steam.app=$steamAppId")
    }
    if (os == "macos") args("--mac-package-identifier", "com.throwingwood.desktop")
    // The actions below read only these, never the script (configuration cache).
    val jdepsTool = jdkTool("jdeps")
    val modules = runtimeModules.toSet()
    val macos = os == "macos"
    val imageName = appName
    val root = rootProject.projectDir
    val staged = packageDir.get().asFile
    doFirst {
        // Every module the jars use must be in runtimeModules.
        val jars = input.listFiles { f -> f.name.endsWith(".jar") }!!.map { it.path }.sorted()
        val jdeps = ProcessBuilder(listOf(jdepsTool, "--print-module-deps", "--ignore-missing-deps",
            "--multi-release", "21", "--class-path", jars.joinToString(File.pathSeparator)) + jars)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val found = jdeps.inputStream.bufferedReader().readText().trim().lines().last().split(",")
        check(jdeps.waitFor() == 0) { "jdeps failed" }
        val missing = found - modules
        check(missing.isEmpty()) { "jdeps finds modules the runtime leaves out: $missing; add them to runtimeModules" }
        out.deleteRecursively()
        depot.deleteRecursively()
    }
    doLast {
        // The depot's root: the .app on macOS, the image's own folder elsewhere,
        // with Steam Input's actions and the licenses beside the launcher.
        val image = if (macos) File(out, "$imageName.app") else File(out, imageName)
        if (macos) {
            depot.mkdirs()
            check(image.renameTo(File(depot, image.name)))
        } else {
            depot.parentFile.mkdirs()
            check(image.renameTo(depot))
        }
        File(root, "desktop/steam/game_actions.vdf").copyTo(File(depot, "game_actions.vdf"))
        val licenses = File(depot, "licenses").apply { mkdirs() }
        File(staged, "sdl-license/SDL3.txt").copyTo(File(licenses, "SDL3.txt"))
        File(staged, "notices/third-party-notices.txt").copyTo(File(licenses, "third-party-notices.txt"))
        mapOf("LICENSE" to "Throwing-Wood.txt", "engine/src/main/assets/Engine/LICENSE" to "kubb-engine.txt",
            "engine/src/main/cpp/CLua/LICENSE" to "Lua.txt", "engine/src/main/cpp/CMusl/COPYRIGHT" to "musl.txt")
            .forEach { (from, to) -> File(root, from).copyTo(File(licenses, to)) }
    }
}

// Local cross-client checks use a separate test process per player. Only the test
// classpath holds this driver, with the same Lua library as desktop gameplay.
tasks.register("mixedClasspath") {
    val runtime = sourceSets.test.get().runtimeClasspath
    val out = layout.buildDirectory.file("mixed-classpath")
    dependsOn(tasks.testClasses, runtime, ":engine:buildDesktopLibrary", ":input:buildGamepads")
    outputs.file(out)
    outputs.upToDateWhen { false }
    doLast { out.get().asFile.writeText(runtime.asPath) }
}
