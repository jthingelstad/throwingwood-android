import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * `third-party-notices.txt`: every library a build bundles with the licence its Maven POM
 * names (or its parent POM's), the bundled sources' own licences (Lua, musl, the fonts and
 * the rest, passed in as `bundled`), and every LICENSE and NOTICE text the libraries' jars
 * carry, each text once. Its inputs are declared values and files, so it runs under the
 * configuration cache: [libraries] reads the POMs while the build is configured.
 */
abstract class ThirdPartyNotices : DefaultTask() {
    /** One line per library: `group:name version<TAB>licence<TAB>url`, licences joined by ` | `. */
    @get:Input abstract val libraries: ListProperty<String>
    /** The libraries' files (jars and aars), read for the texts they carry. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val artifacts: ConfigurableFileCollection
    /** `title<TAB>path` for each bundled source's licence file, in the order shown. */
    @get:Input abstract val bundledTitles: ListProperty<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val bundled: ConfigurableFileCollection
    @get:Input abstract val product: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun write() {
        val out = StringBuilder()
        out.append("${product.get()}: third-party notices\n\n")
        out.append("This build contains the third-party software below. Each part is under its own\n")
        out.append("licence: the libraries' as their Maven POMs name them, then the full licence texts of\n")
        out.append("the sources and fonts bundled with the game, then every licence and notice text the\n")
        out.append("libraries themselves carry.\n\n")
        out.append(rule("Libraries"))
        for (line in libraries.get()) {
            val (id, licence, url) = (line.split('\t') + listOf("", "")).take(3)
            out.append(id).append('\n')
            licence.split(" | ").zip(url.split(" | ") + List(8) { "" }).forEach { (l, u) ->
                out.append("    ").append(l.ifBlank { "Licence not named in its POM" })
                if (u.isNotBlank()) out.append(" <").append(u).append('>')
                out.append('\n')
            }
        }
        out.append('\n').append(rule("Bundled sources and fonts"))
        for (entry in bundledTitles.get()) {
            val (title, path) = entry.split('\t')
            out.append("--- ").append(title).append("\n\n").append(File(path).readText().trimEnd()).append("\n\n")
        }
        out.append(rule("Texts the libraries carry"))
        // each text once, with every library that carries it
        val texts = linkedMapOf<String, Triple<String, String, MutableSet<String>>>()
        for (file in artifacts.files.sortedBy { it.name }) for ((name, text) in carried(file)) {
            val key = MessageDigest.getInstance("SHA-256").digest(text.trim().toByteArray()).joinToString("") { "%02x".format(it) }
            texts.getOrPut(key) { Triple(name, text, sortedSetOf()) }.third.add(file.name)
        }
        for ((name, text, files) in texts.values) {
            out.append("--- ").append(name).append(", in ").append(files.joinToString(", ")).append("\n\n")
            out.append(text.trimEnd()).append("\n\n")
        }
        val file = outputDir.get().file("third-party-notices.txt").asFile
        file.parentFile.mkdirs()
        file.writeText(out.toString())
    }

    private fun rule(title: String) = "== $title ${"=".repeat(maxOf(3, 86 - title.length))}\n\n"

    /** The LICENSE, NOTICE and COPYING files in a jar, or in an aar's classes.jar. */
    private fun carried(file: File): List<Pair<String, String>> {
        if (!file.isFile || file.extension !in setOf("jar", "aar")) return emptyList()
        val found = mutableListOf<Pair<String, String>>()
        fun scan(zip: ZipInputStream) {
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                when {
                    entry.isDirectory -> {}
                    name == "classes.jar" -> scan(ZipInputStream(zip))
                    Regex("""(?i)^META-INF/(.+/)?(LICEN[CS]E|NOTICE|COPYING)[^/]*$""").matches(name) &&
                        !name.endsWith(".class") -> found += name to zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        file.inputStream().use { scan(ZipInputStream(it)) }
        return found
    }
}

/**
 * The libraries of [configuration] and the licences their POMs name, following parent POMs,
 * read when the build is configured (a provider, so only when the notices are built).
 */
fun Project.pomLicences(configuration: Provider<Configuration>): Provider<List<String>> = provider {
    val ids = configuration.get().incoming.resolutionResult.allComponents
        .mapNotNull { it.id as? ModuleComponentIdentifier }.distinct().sortedBy { it.displayName }
    val poms = mutableMapOf<String, File?>()
    fun pom(group: String, name: String, version: String): File? = poms.getOrPut("$group:$name:$version") {
        val dep = dependencies.create("$group:$name:$version@pom")
        configurations.detachedConfiguration(dep).apply { isTransitive = false }.resolve().singleOrNull()
    }
    val resolved = dependencies.createArtifactResolutionQuery().forComponents(ids)
        .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java).execute()
    val direct = resolved.resolvedComponents.associate { c ->
        (c.id as ModuleComponentIdentifier).displayName to
            c.getArtifacts(MavenPomArtifact::class.java).mapNotNull { (it as? org.gradle.api.artifacts.result.ResolvedArtifactResult)?.file }.firstOrNull()
    }
    val xml = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
    fun licences(file: File?, depth: Int = 0): List<Pair<String, String>> {
        if (file == null || depth > 6) return emptyList()
        val doc = xml.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("license")
        val own = (0 until nodes.length).map { i ->
            val el = nodes.item(i) as org.w3c.dom.Element
            fun text(tag: String) = el.getElementsByTagName(tag).item(0)?.textContent?.trim().orEmpty()
            text("name") to text("url")
        }
        if (own.isNotEmpty()) return own
        val parent = doc.documentElement.getElementsByTagName("parent").item(0) as? org.w3c.dom.Element ?: return emptyList()
        fun p(tag: String) = parent.getElementsByTagName(tag).item(0)?.textContent?.trim().orEmpty()
        return licences(runCatching { pom(p("groupId"), p("artifactId"), p("version")) }.getOrNull(), depth + 1)
    }
    ids.map { id ->
        val l = licences(direct[id.displayName])
        "${id.group}:${id.module} ${id.version}\t${l.joinToString(" | ") { it.first }}\t${l.joinToString(" | ") { it.second }}"
    }
}

/** The licences of what the game bundles from source: the same in every package. */
fun Project.bundledLicences(): List<Pair<String, File>> = listOf(
    "Kubb: Throwing Wood (MIT)" to "LICENSE",
    "kubb-engine (MIT)" to "engine/src/main/assets/Engine/LICENSE",
    "Lua 5.4 (MIT)" to "engine/src/main/cpp/CLua/LICENSE",
    "musl's maths (MIT)" to "engine/src/main/cpp/CMusl/COPYRIGHT",
    "Inter (SIL Open Font License 1.1)" to "renderer/src/main/assets/OFL-Inter.txt",
    "Londrina Solid (SIL Open Font License 1.1)" to "renderer/src/main/assets/OFL-LondrinaSolid.txt",
).map { (title, path) -> title to rootProject.file(path) }

/** Points [task] at [runtime]: its libraries, their files and the bundled licences. */
fun Project.noticesFrom(task: ThirdPartyNotices, runtime: Provider<Configuration>, artifactType: String?) {
    task.libraries.set(pomLicences(runtime))
    task.artifacts.from(runtime.map { c ->
        c.incoming.artifactView {
            lenient(true)
            componentFilter { it is ModuleComponentIdentifier }
            if (artifactType != null) attributes.attribute(org.gradle.api.attributes.Attribute.of("artifactType", String::class.java), artifactType)
        }.files
    })
    val bundled = bundledLicences()
    task.bundledTitles.set(bundled.map { (title, file) -> title + "\t" + file.path })
    task.bundled.from(bundled.map { it.second })
}
