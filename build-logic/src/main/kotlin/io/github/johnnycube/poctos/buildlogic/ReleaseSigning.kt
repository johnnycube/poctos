package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.io.IOException

/**
 * Where the release key comes from (docs/RELEASING.md). The keystore and its password never live in the repository:
 * by default they sit in `~/keys/poctos` of the person who releases, and each setting can be overridden by a Gradle
 * property or an environment variable of the same name.
 *
 * Only an invocation that names the task `releaseApk` signs. Every other one (`build`, `check`, `assembleRelease`)
 * builds the unsigned release APK and reads neither the settings nor a key file, on the machine that holds the key as
 * anywhere else: a build of some working tree must not leave an APK with the release signature behind. For
 * `releaseApk`, settings that are present but incomplete never fall back to an unsigned APK silently.
 */
sealed interface ReleaseSigning {
    /** Store and key share one password (owner decision, docs/RELEASING.md). */
    class Key(val keystore: File, val password: String, val alias: String) : ReleaseSigning {
        // Build logs and exception messages may print this object; the password must never appear there.
        override fun toString(): String = "Key(keystore=$keystore, alias=$alias)"
    }

    /** The invocation does not ask for the key, or nothing is configured and the default keystore does not exist. */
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

        /** The one task that signs (app-android/build.gradle.kts). */
        const val SIGNING_TASK = "releaseApk"

        /**
         * Whether an invocation with [taskNames] on its command line asks for the key: it names [SIGNING_TASK] in
         * full, with or without a project path. An abbreviation that Gradle would resolve to it does not count, so a
         * typo cannot open the key; releaseApk then fails for want of it.
         */
        fun requested(taskNames: List<String>): Boolean = taskNames.any { it.substringAfterLast(':') == SIGNING_TASK }

        /**
         * Why a build must stop although the key was read, or null. [requested] sees the words of the command line,
         * and a word can be the task's name without the task being run: as the argument of an option, in
         * `assembleRelease help --task releaseApk`, it would sign an APK that never passed [signingTask] and its
         * checks. So a [Key] is only good for a build whose [graph], the paths of the tasks it will run, holds
         * [signingTask].
         */
        fun refusal(signing: ReleaseSigning, graph: Collection<String>, signingTask: String): String? =
            if (signing is Key && signingTask !in graph) {
                "Only the task $SIGNING_TASK signs: the command line names it, so the release key was read, " +
                    "but this build does not run $signingTask. See docs/RELEASING.md."
            } else {
                null
            }

        /**
         * Resolves the signing settings, for an invocation that [requested] the key; any other is [Unsigned] and
         * nothing is read. [setting] returns the Gradle property or environment variable of a name. Relative paths are
         * resolved against [baseDir], and a leading `~/` against [userHome].
         */
        fun resolve(
            requested: Boolean,
            setting: (String) -> String?,
            userHome: File,
            baseDir: File,
            readText: (File) -> String = File::readText,
        ): ReleaseSigning {
            if (!requested) return Unsigned("Only the task $SIGNING_TASK, named in full, signs.")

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
                val text = try {
                    readText(file)
                } catch (_: IOException) {
                    // The path alone: nothing of what the failed read reports goes into a build log.
                    return Misconfigured("The password file $file cannot be read.")
                }
                text.trimEnd('\n', '\r').ifEmpty { return Misconfigured("The password file $file is empty.") }
            }
            return Key(keystore, password, value(KEY_ALIAS) ?: DEFAULT_ALIAS)
        }
    }
}
