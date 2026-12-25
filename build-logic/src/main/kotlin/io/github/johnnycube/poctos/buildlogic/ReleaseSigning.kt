package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey

/**
 * Where the two signing keys come from (docs/RELEASING.md): the release key, which signs an APK, and the upload key, which signs
 * the bundle for Google Play. What GitHub publishes is signed by tools/sign-release.py, with the settings of the release key.
 * Neither keystore nor its password lives in the repository: whoever releases names the keystore in [Use.keystore]. Each setting
 * is a Gradle property or an environment variable of the same name.
 *
 * Only an invocation that names the task of a key ([Use.task]) reads that key, and it reads no other. Every other one (`build`,
 * `check`, `assembleRelease`, `bundleRelease`) builds unsigned files and reads neither the settings nor a key file, on the
 * machine that holds the keys as anywhere else: a build of some working tree must not leave a signed file behind. Settings that
 * are present but incomplete never fall back to an unsigned file silently.
 *
 * The release key signs only an APK and the upload key only a bundle. Three rules hold that: the release key becomes AGP's
 * `signingConfig`, which would sign a bundle too, so no bundle is built beside it ([refusal]); the upload key never becomes one,
 * [PlayBundle] signs with it; and a keystore given to the wrong task is recognised by its certificate ([resolve]).
 */
sealed interface ReleaseSigning {
    /** What a key signs, and the names of its settings. */
    enum class Use(val task: String, prefix: String, val defaultAlias: String, val keyName: String) {
        RELEASE("releaseApk", "POCTOS_RELEASE", "poctos", "release"),
        PLAY_UPLOAD("playBundle", "POCTOS_PLAY_UPLOAD", "poctos-upload", "upload"),
        ;

        val keystore = "${prefix}_KEYSTORE"
        val passwordFile = "${prefix}_KEYSTORE_PASSWORD_FILE"
        val password = "${prefix}_KEYSTORE_PASSWORD"
        val alias = "${prefix}_KEY_ALIAS"
    }

    /** A key that was read and fits its [use]. Store and key share one password (docs/RELEASING.md). */
    class Key(val use: Use, val keystore: File, val password: String, val alias: String) : ReleaseSigning {
        // Build logs and exception messages may print this object; the password must never appear there.
        override fun toString(): String = "Key(use=$use, keystore=$keystore, alias=$alias)"
    }

    /** The invocation does not ask for a key, or nothing is configured. */
    data class Unsigned(val reason: String) : ReleaseSigning

    /** Something is configured, but it cannot sign. Only the tasks that need the key fail, with [problem]. */
    data class Misconfigured(val problem: String) : ReleaseSigning

    /** Something is asked for that must not be signed. The build stops before its first task, with [problem]. */
    data class Refused(val problem: String) : ReleaseSigning

    companion object {
        /**
         * The SHA-256 of the release certificate, public as in docs/RELEASING.md and SECURITY.md. The release task takes no
         * other key and the upload task not this one. A fork puts its own certificate here.
         */
        const val RELEASE_CERTIFICATE = "2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57"

        /**
         * AGP's properties of this prefix, which Android Studio sets for "Generate Signed App Bundle or APK", put a key of their
         * own in the place of every `signingConfig`: any key would sign the APK and the bundle, past every rule here.
         */
        const val INJECTED_SIGNING = "android.injected.signing."

        /** The least length of an RSA key that Google Play takes. */
        private const val RSA_BITS = 2048

        /** The task of AGP that writes the bundle, and signs it when the build type has a key. */
        private const val AGP_BUNDLE_TASK = "signReleaseBundle"
        private const val VERIFY_BUNDLE_TASK = "verifyBundleIsRelease"
        private val BUNDLE_TASKS = Regex("(sign|package)\\w*Bundle|bundle(Release|Debug|Minified)?|playBundle|$VERIFY_BUNDLE_TASK")

        /**
         * The keys that an invocation with [taskNames] on its command line asks for: those whose task it names in full, with or
         * without a project path. An abbreviation that Gradle would resolve to one does not count, so a typo cannot open a key;
         * the task then fails for want of it.
         */
        fun requested(taskNames: List<String>): Set<Use> =
            Use.entries.filterTo(mutableSetOf()) { use -> taskNames.any { it.substringAfterLast(':') == use.task } }

        /**
         * Why a build must stop before its first task, or null. [requested] sees the words of the command line, and a word can
         * be a task's name without the task being run: as the argument of an option, in
         * `assembleRelease help --task releaseApk`, it would sign an APK that never passed releaseApk and its checks. So a [Key]
         * is only good for a build whose [graph], the paths of the tasks it will run, holds the key's task in [project], and
         * nothing that makes the other kind of file.
         */
        fun refusal(signing: ReleaseSigning, graph: Collection<String>, project: String): String? {
            if (signing is Refused) return signing.problem
            val own = graph.filter { it.substringBeforeLast(':') == project }.map { it.substringAfterLast(':') }
            val bundles = own.filter(BUNDLE_TASKS::matches).sorted()
            val use = (signing as? Key)?.use
            return when {
                use != null && use.task !in own ->
                    "Only the task ${use.task} signs with the ${use.keyName} key: the command line names it, so the key was read, " +
                        "but this build does not run $project:${use.task}. See docs/RELEASING.md."
                use == Use.RELEASE && bundles.isNotEmpty() ->
                    "The release key signs an APK and never a bundle, but this build also runs ${bundles.joinToString()}. Build the " +
                        "bundle without ${Use.RELEASE.task}. See docs/RELEASING.md."
                Use.PLAY_UPLOAD.task in own && use != Use.PLAY_UPLOAD -> {
                    val reason = when (signing) {
                        is Unsigned -> signing.reason
                        is Misconfigured -> signing.problem
                        else -> ""
                    }
                    "${Use.PLAY_UPLOAD.task} needs the upload key. $reason See docs/RELEASING.md."
                }
                use == Use.PLAY_UPLOAD && Use.RELEASE.task in own ->
                    "One key per build: this one runs ${Use.RELEASE.task} beside ${Use.PLAY_UPLOAD.task}. See docs/RELEASING.md."
                // The rule above goes by the names of AGP's tasks. Whoever checks the bundle notices when AGP changes them.
                VERIFY_BUNDLE_TASK in own && AGP_BUNDLE_TASK !in own ->
                    "AGP no longer makes the bundle in $AGP_BUNDLE_TASK: put the new name into ReleaseSigning, or the release key could sign one."
                else -> null
            }
        }

        /**
         * Resolves the signing settings for an invocation with [taskNames] on its command line; one that names no signing task
         * is [Unsigned] and nothing is read. [setting] returns the Gradle property or environment variable of a name, and
         * [injected] are the names of the Gradle properties that begin with [INJECTED_SIGNING]. Relative paths are resolved
         * against [baseDir], and a leading `~/` against [userHome].
         */
        fun resolve(
            taskNames: List<String>,
            setting: (String) -> String?,
            injected: Set<String>,
            userHome: File,
            baseDir: File,
            readText: (File) -> String = File::readText,
            releaseCertificate: String = RELEASE_CERTIFICATE,
        ): ReleaseSigning {
            if (injected.isNotEmpty()) {
                return Refused(
                    "${injected.sorted().joinToString()} would sign with a key of its own, past the rules of docs/RELEASING.md: build without it.",
                )
            }
            val requested = requested(taskNames)
            if (requested.isEmpty()) {
                return Unsigned("Only ${named(Use.entries)}, named in full, sign.")
            }
            val use = requested.singleOrNull()
                ?: return Refused("One key per build: run ${named(requested)} one after the other. See docs/RELEASING.md.")

            fun value(name: String) = setting(name)?.takeIf { it.isNotBlank() }
            fun path(value: String): File = when {
                value.startsWith("~/") -> File(userHome, value.removePrefix("~/"))
                File(value).isAbsolute -> File(value)
                else -> File(baseDir, value)
            }

            val explicit = listOf(use.keystore, use.passwordFile, use.password, use.alias).filter { value(it) != null }
            if (explicit.isEmpty()) return Unsigned("${use.keystore} is not set, so there is no ${use.keyName} keystore.")
            val keystore = value(use.keystore)?.let(::path)
                ?: return Misconfigured("${explicit.joinToString()} set, but ${use.keystore} is not.")
            if (!keystore.isFile) {
                return Misconfigured("The ${use.keyName} keystore $keystore, set by ${use.keystore}, is not a file.")
            }

            val password = value(use.password) ?: run {
                val file = value(use.passwordFile)?.let(::path) ?: File(keystore.path + ".password")
                if (!file.isFile) {
                    return Misconfigured(
                        "The ${use.keyName} keystore $keystore has no password: set ${use.passwordFile} or ${use.password}, " +
                            "or put it in $file.",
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
            val key = Key(use, keystore, password, value(use.alias) ?: use.defaultAlias)
            val entry = entry(key) ?: return Misconfigured(
                "The ${use.keyName} keystore $keystore cannot be used: it is no PKCS12 keystore, the password is another one, or it " +
                    "holds no key with the alias ${key.alias}.",
            )
            return wrongKey(use, entry, releaseCertificate)?.let { Refused("$it Nothing was signed. See docs/RELEASING.md.") } ?: key
        }

        private fun named(uses: Collection<Use>): String = uses.joinToString(" and ") { it.task }

        /** The private key and the certificate of [key], or null when its keystore does not give them. */
        fun entry(key: Key): KeyStore.PrivateKeyEntry? = try {
            val password = key.password.toCharArray()
            val store = KeyStore.getInstance("PKCS12")
            key.keystore.inputStream().use { store.load(it, password) }
            store.getEntry(key.alias, KeyStore.PasswordProtection(password)) as? KeyStore.PrivateKeyEntry
        } catch (_: IOException) {
            null
        } catch (_: GeneralSecurityException) {
            null
        }

        /** Why the key in [entry] must not be used for [use], or null: each keystore could be given to either task. */
        private fun wrongKey(use: Use, entry: KeyStore.PrivateKeyEntry, releaseCertificate: String): String? {
            val certificate = MessageDigest.getInstance("SHA-256").digest(entry.certificate.encoded).joinToString(":") { "%02X".format(it) }
            val bits = (entry.certificate.publicKey as? RSAPublicKey)?.modulus?.bitLength()
            return when {
                use == Use.RELEASE && certificate != releaseCertificate ->
                    "${use.task} signs with the release key alone, whose certificate is $releaseCertificate. The keystore's is $certificate."
                use == Use.PLAY_UPLOAD && certificate == releaseCertificate ->
                    "The keystore for ${use.task} holds the release key. It never signs a bundle and never goes to Google."
                use == Use.PLAY_UPLOAD && (bits == null || bits < RSA_BITS) ->
                    "Google Play takes an upload key with RSA of $RSA_BITS bits or more. The keystore's has " +
                        (if (bits == null) "${entry.certificate.publicKey.algorithm}." else "$bits bits.")
                else -> null
            }
        }
    }
}
