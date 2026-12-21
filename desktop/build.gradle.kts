import org.gradle.process.ProcessForkOptions
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import javax.imageio.ImageIO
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
sourceSets.test { resources.srcDir("../pitch/src/androidUnitTest/resources/references") }
val libraries = files(project(":engine").layout.buildDirectory.dir("desktop"),
    project(":input").layout.buildDirectory.dir("desktop"))
// Windows finds a JNI library's own dependencies (SDL3.dll) on PATH, not
// beside the library, so the native directories go on PATH there too.
fun ProcessForkOptions.nativeLibraries() {
    if (os != "windows") return
    val key = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
    environment(key, libraries.asPath + File.pathSeparator + (environment[key] ?: ""))
}
tasks.assemble {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
}
tasks.named<JavaExec>("run") {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    systemProperty("java.library.path", libraries.asPath)
    nativeLibraries()
}
tasks.test {
    // ApiExchangesTest reads every module's main sources for the api routes the app sends
    inputs.files(listOf("pitch", "ui", "desktop", "app").map { m ->
        rootProject.fileTree(m) { include("src/*/kotlin/**/*.kt"); exclude("src/*Test/**", "src/test/**") }
    }).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("apiSources")
    dependsOn(":input:buildVirtualPad")
    inputs.file(project(":engine").layout.buildDirectory.file("desktop/"+System.mapLibraryName("kubb")))
    for (lib in listOf("gamepads","virtualpad"))
        inputs.file(project(":input").layout.buildDirectory.file("desktop/"+System.mapLibraryName(lib)))
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    systemProperty("java.library.path", libraries.asPath)
    // Games under test keep keys in their temporary folders, never in the player's store.
    systemProperty("throwingwood.keyring", "off")
    nativeLibraries()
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
    val out = packageDir.map { it.file("icon." + mapOf("macos" to "icns", "windows" to "ico").getOrDefault(os, "png")) }
    inputs.file(art)
    outputs.file(out)
    doLast { writeIcon(art, out.get().asFile) }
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
    outputs.dir(depot)
    executable(jdkTool("jpackage"))
    args("--type", "app-image", "--name", appName, "--app-version", appVersion.substringBefore('-'),
        "--description", "Kubb: Throwing Wood", "--dest", out,
        "--input", input, "--main-jar", tasks.jar.get().archiveFileName.get(),
        "--main-class", application.mainClass.get(),
        "--add-modules", runtimeModules.joinToString(","),
        "--java-options", "-Djava.library.path=\$APPDIR/native",
        "--icon", appIcon.get().outputs.files.singleFile)
    if (os == "macos") args("--mac-package-identifier", "com.throwingwood.desktop")
    doFirst {
        // Every module the jars use must be in runtimeModules.
        val jars = input.listFiles { f -> f.name.endsWith(".jar") }!!.map { it.path }.sorted()
        val jdeps = ProcessBuilder(listOf(jdkTool("jdeps"), "--print-module-deps", "--ignore-missing-deps",
            "--multi-release", "21", "--class-path", jars.joinToString(File.pathSeparator)) + jars)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val found = jdeps.inputStream.bufferedReader().readText().trim().lines().last().split(",")
        check(jdeps.waitFor() == 0) { "jdeps failed" }
        val missing = found - runtimeModules.toSet()
        check(missing.isEmpty()) { "jdeps finds modules the runtime leaves out: $missing; add them to runtimeModules" }
        delete(out, depot)
    }
    doLast {
        // The depot's root: the .app on macOS, the image's own folder elsewhere,
        // with Steam Input's actions and the licenses beside the launcher.
        val image = if (os == "macos") File(out, "$appName.app") else File(out, appName)
        if (os == "macos") {
            depot.mkdirs()
            check(image.renameTo(File(depot, image.name)))
        } else {
            depot.parentFile.mkdirs()
            check(image.renameTo(depot))
        }
        rootProject.file("desktop/steam/game_actions.vdf").copyTo(File(depot, "game_actions.vdf"))
        val licenses = File(depot, "licenses").apply { mkdirs() }
        packageDir.get().file("sdl-license/SDL3.txt").asFile.copyTo(File(licenses, "SDL3.txt"))
        packageDir.get().file("notices/third-party-notices.txt").asFile.copyTo(File(licenses, "third-party-notices.txt"))
        mapOf("LICENSE" to "Throwing-Wood.txt", "engine/src/main/assets/Engine/LICENSE" to "kubb-engine.txt",
            "engine/src/main/cpp/CLua/LICENSE" to "Lua.txt", "engine/src/main/cpp/CMusl/COPYRIGHT" to "musl.txt")
            .forEach { (from, to) -> rootProject.file(from).copyTo(File(licenses, to)) }
    }
}

/** A square PNG scaled to each size an OS's icon holds: ICNS and ICO hold PNGs. */
fun writeIcon(art: File, out: File) {
    val source = ImageIO.read(art)
    fun png(size: Int): ByteArray {
        var image = source
        while (image.width > size) {
            val next = maxOf(size, image.width / 2)
            val scaled = BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB)
            scaled.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                drawImage(image, 0, 0, next, next, null)
                dispose()
            }
            image = scaled
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
    out.parentFile.mkdirs()
    val data = DataOutputStream(out.outputStream().buffered())
    data.use { d ->
        when (out.extension) {
            "icns" -> {
                val entries = listOf("icp4" to 16, "icp5" to 32, "ic07" to 128, "ic08" to 256, "ic09" to 512,
                    "ic10" to 1024, "ic11" to 32, "ic12" to 64, "ic13" to 256, "ic14" to 512).map { it.first to png(it.second) }
                d.writeBytes("icns")
                d.writeInt(8 + entries.sumOf { e -> 8 + e.second.size })
                for ((type, bytes) in entries) { d.writeBytes(type); d.writeInt(8 + bytes.size); d.write(bytes) }
            }
            "ico" -> {
                val images = listOf(16, 24, 32, 48, 64, 128, 256).map { s -> s to png(s) }
                fun le16(v: Int) { d.write(v and 0xff); d.write(v shr 8 and 0xff) }
                fun le32(v: Int) { le16(v and 0xffff); le16(v ushr 16) }
                le16(0); le16(1); le16(images.size)
                var offset = 6 + 16 * images.size
                for ((size, bytes) in images) {
                    d.write(size and 0xff); d.write(size and 0xff); d.write(0); d.write(0)
                    le16(1); le16(32); le32(bytes.size); le32(offset)
                    offset += bytes.size
                }
                for ((_, bytes) in images) d.write(bytes)
            }
            else -> d.write(png(512))
        }
    }
}
