plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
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
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$os-$arch:1.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    testImplementation(kotlin("test"))
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
application { mainClass.set("com.throwingwood.desktop.MainKt") }
val libraries = files(project(":engine").layout.buildDirectory.dir("desktop"),
    project(":input").layout.buildDirectory.dir("desktop"))
tasks.named<JavaExec>("run") {
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    systemProperty("java.library.path", libraries.asPath)
}
tasks.test {
    dependsOn(":input:buildVirtualPad")
    dependsOn(":engine:buildDesktopLibrary", ":input:buildGamepads")
    systemProperty("java.library.path", libraries.asPath)
}
