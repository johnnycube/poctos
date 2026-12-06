package io.github.johnnycube.poctos.buildlogic

import java.io.File

/**
 * Where the release key comes from (docs/RELEASING.md). The keystore and its password never live in the repository:
 * by default they sit in `~/keys/poctos` of the person who releases, and each setting can be overridden by a Gradle
 * property or an environment variable of the same name.
 *
 * A machine without a keystore (CI, every contributor) builds an unsigned release APK, so `./gradlew build` works
 * without the key. Signing settings that are present but incomplete never fall back to an unsigned APK silently.
 */
sealed interface ReleaseSigning {
    /** Store and key share one password (owner decision, docs/RELEASING.md). */
    class Key(val keystore: File, val password: String, val alias: String) : ReleaseSigning {
        // Build logs and exception messages may print this object; the password must never appear there.
        override fun toString(): String = "Key(keystore=$keystore, alias=$alias)"
    }

    /** Nothing is configured and the default keystore does not exist. */
    data class Unsigned(val reason: String) : ReleaseSigning

    /** Something is configured, but it cannot sign. Only the tasks that need the key fail, with [problem]. */
    data class Misconfigured(val problem: String) : ReleaseSigning

    companion object {
        const val KEYSTORE = "POCTOS_RELEASE_KEYSTORE"
        const val PASSWORD_FILE = "POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE"
        const val PASSWORD = "POCTOS_RELEASE_KEYSTORE_PASSWORD"
        const val KEY_ALIAS = "POCTOS_RELEASE_KEY_ALIAS"
        const val DEFAULT_ALIAS = "poctos"

        /** The default keystore, relative to the user's home directory. Its password file sits beside it. */
        const val DEFAULT_KEYSTORE = "keys/poctos/release.jks"

        /**
         * Resolves the signing settings. [setting] returns the Gradle property or environment variable of a name.
         * Relative paths are resolved against [baseDir], and a leading `~/` against [userHome].
         */
        fun resolve(
            setting: (String) -> String?,
            userHome: File,
            baseDir: File,
            readText: (File) -> String = File::readText,
        ): ReleaseSigning {
            fun value(name: String) = setting(name)?.takeIf { it.isNotBlank() }
            fun path(value: String): File = when {
                value.startsWith("~/") -> File(userHome, value.removePrefix("~/"))
                File(value).isAbsolute -> File(value)
                else -> File(baseDir, value)
            }

            val explicit = listOf(KEYSTORE, PASSWORD_FILE, PASSWORD, KEY_ALIAS).filter { value(it) != null }
            val keystore = value(KEYSTORE)?.let(::path) ?: File(userHome, DEFAULT_KEYSTORE)
            if (!keystore.isFile) {
                return if (explicit.isEmpty()) {
                    Unsigned("No release keystore at $keystore.")
                } else {
                    Misconfigured("${explicit.joinToString()} set, but the release keystore $keystore is not a file.")
                }
            }

            val password = value(PASSWORD) ?: run {
                val file = value(PASSWORD_FILE)?.let(::path) ?: File(keystore.path + ".password")
                if (!file.isFile) {
                    return Misconfigured(
                        "The release keystore $keystore has no password: set $PASSWORD_FILE or $PASSWORD, or put it in $file.",
                    )
                }
                // Only the line break an editor or `echo` adds is dropped; any other character belongs to the password.
                readText(file).trimEnd('\n', '\r').ifEmpty { return Misconfigured("The password file $file is empty.") }
            }
            return Key(keystore, password, value(KEY_ALIAS) ?: DEFAULT_ALIAS)
        }
    }
}
