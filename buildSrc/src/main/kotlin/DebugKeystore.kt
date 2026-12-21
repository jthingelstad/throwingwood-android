import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

/**
 * This project's own debug key store, made with keytool the first time a build needs it.
 * Debug and self-built APKs sign with it, never with the machine's shared
 * ~/.android/debug.keystore and never with a release key (Preview and Play builds come out
 * of Gradle unsigned and are signed by hand, docs/PREVIEW.md). Its passwords are the
 * debug convention's, `android`: the key proves nothing and is not a secret. A value
 * source, so the configuration cache checks it is still there on every build.
 */
abstract class DebugKeystore : ValueSource<String, DebugKeystore.Parameters> {
    interface Parameters : ValueSourceParameters { val path: Property<String> }
    @get:Inject abstract val exec: ExecOperations

    override fun obtain(): String {
        val store = File(parameters.path.get()).absoluteFile
        if (!store.isFile) {
            store.parentFile.mkdirs()
            val keytool = File(System.getProperty("java.home"), "bin/keytool" + if (File.separatorChar == '\\') ".exe" else "")
            exec.exec {
                commandLine(keytool.path, "-genkeypair", "-keystore", store.path, "-storetype", "PKCS12",
                    "-storepass", PASSWORD, "-keypass", PASSWORD, "-alias", ALIAS, "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "10000", "-dname", "CN=Throwing Wood debug, O=Throwing Wood, C=US")
            }
        }
        return store.path
    }

    companion object {
        const val ALIAS = "throwingwooddebug"
        const val PASSWORD = "android"
    }
}
