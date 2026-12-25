package io.github.johnnycube.poctos.buildlogic

import io.github.johnnycube.poctos.buildlogic.ReleaseSigning.Use
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The keys here are made for the test and lie in its own folders ([TestKeys]). */
class ReleaseSigningTest {
    private val home: File = Files.createTempDirectory("home").toFile()
    private val project: File = Files.createTempDirectory("project").toFile()
    private val keystore = File(home, "keys/release.jks")
    private val release = Use.RELEASE
    private val upload = Use.PLAY_UPLOAD

    private fun resolve(
        vararg settings: Pair<String, String>,
        tasks: List<String> = listOf("releaseApk"),
        injected: Set<String> = emptySet(),
    ) = ReleaseSigning.resolve(tasks, settings.toMap()::get, injected, home, project, releaseCertificate = TestKeys.releaseCertificate)

    private fun File.create(content: String): File = apply {
        parentFile.mkdirs()
        writeText(content)
    }

    /** The keystore [from], at this path, with its password beside it unless [password] is null. */
    private fun File.create(from: File = TestKeys.release, password: String? = TestKeys.PASSWORD): File = apply {
        from.copyTo(this, overwrite = true)
        password?.let { File("$path.password").writeText(it) }
    }

    /** Both keys at their places and both settings made, as on the maintainer's machine. */
    private fun bothSettings(): Array<Pair<String, String>> = arrayOf(
        release.keystore to keystore.create().path,
        upload.keystore to File(home, "keys/upload.jks").create(TestKeys.upload).path,
    )

    private fun refusal(signing: ReleaseSigning, vararg tasks: String) =
        ReleaseSigning.refusal(signing, tasks.map { if (it.startsWith(":")) it else ":app-android:$it" }, ":app-android")

    // Which key an invocation reads.

    @Test
    fun `only the task of a key asks for it, by its whole name`() {
        assertEquals(setOf(release), ReleaseSigning.requested(listOf("releaseApk")))
        assertEquals(setOf(release), ReleaseSigning.requested(listOf("clean", "build", ":app-android:releaseApk")))
        assertEquals(setOf(upload), ReleaseSigning.requested(listOf("playBundle")))
        assertEquals(setOf(upload), ReleaseSigning.requested(listOf("build", ":app-android:playBundle")))
        assertEquals(setOf(release, upload), ReleaseSigning.requested(listOf("playBundle", "releaseApk")))

        val others = listOf(
            "build", "check", "assemble", "assembleRelease", ":app-android:assembleRelease", "packageRelease", "verifyMinifiedIsRelease",
            "bundle", "bundleRelease", "signReleaseBundle", "verifyBundleIsRelease",
            // Gradle would run the task for an abbreviation. The key stays closed, and the task fails for want of it.
            "relApk", "rA", "releaseAp", "releaseapk", "releaseApkAgain", ":releaseApk:build",
            "plB", "plaBu", "playBundl", "playbundle", "playBundleAgain", ":playBundle:build",
        )
        for (other in others) assertEquals(emptySet(), ReleaseSigning.requested(listOf("clean", other)), other)
        assertEquals(emptySet(), ReleaseSigning.requested(emptyList()))
    }

    @Test
    fun `an invocation that names neither task reads no setting and no file, and builds unsigned files`() {
        for (tasks in listOf(
            listOf("build"),
            listOf("assembleRelease"),
            listOf("bundleRelease"),
            listOf("assembleRelease", "bundleRelease"),
        )) {
            val signing = ReleaseSigning.resolve(
                taskNames = tasks,
                setting = { name -> error("read the setting $name") },
                injected = emptySet(),
                userHome = home,
                baseDir = project,
                readText = { file -> error("read $file") },
            )

            assertEquals(ReleaseSigning.Unsigned("Only releaseApk and playBundle, named in full, sign."), signing)
            assertNull(refusal(signing, "packageRelease", "signReleaseBundle", "bundleRelease"))
        }
    }

    @Test
    fun `each task reads its own settings and no other`() {
        val settings = bothSettings().toMap()
        for ((use, other) in listOf(release to upload, upload to release)) {
            val signing = ReleaseSigning.resolve(
                taskNames = listOf(use.task),
                setting = { name ->
                    assertFalse(name in listOf(other.keystore, other.passwordFile, other.password, other.alias), name)
                    settings[name]
                },
                injected = emptySet(),
                userHome = home,
                baseDir = project,
                readText = { file ->
                    assertEquals(settings.getValue(use.keystore) + ".password", file.path)
                    file.readText()
                },
                releaseCertificate = TestKeys.releaseCertificate,
            )

            val key = assertIs<ReleaseSigning.Key>(signing)
            assertEquals(use, key.use)
            assertEquals(settings[use.keystore], key.keystore.path)
        }
        assertEquals("poctos", release.defaultAlias)
        assertEquals("poctos-upload", upload.defaultAlias)
        assertEquals("POCTOS_RELEASE_KEYSTORE", release.keystore)
        assertEquals("POCTOS_PLAY_UPLOAD_KEYSTORE", upload.keystore)
        assertEquals("POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD_FILE", upload.passwordFile)
        assertEquals("POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD", upload.password)
        assertEquals("POCTOS_PLAY_UPLOAD_KEY_ALIAS", upload.alias)
    }

    @Test
    fun `broken settings do not disturb an invocation that does not ask for the key`() {
        assertIs<ReleaseSigning.Unsigned>(
            resolve(release.keystore to "missing.jks", upload.keystore to "missing.jks", tasks = listOf("assembleRelease")),
        )
    }

    @Test
    fun `both tasks in one build read no key and stop it`() {
        val signing = ReleaseSigning.resolve(
            taskNames = listOf("releaseApk", "playBundle"),
            setting = { name -> error("read the setting $name") },
            injected = emptySet(),
            userHome = home,
            baseDir = project,
            readText = { file -> error("read $file") },
        )

        assertContains(assertIs<ReleaseSigning.Refused>(signing).problem, "One key per build")
        assertEquals(signing.problem, refusal(signing, "releaseApk", "playBundle"))
        assertEquals(signing.problem, refusal(signing, ":help"))
    }

    /** AGP takes these properties before every signingConfig, for the APK and the bundle alike. */
    @Test
    fun `a key that is injected into AGP stops every build`() {
        val injected = setOf("android.injected.signing.store.file", "android.injected.signing.key.alias")
        for (tasks in listOf(listOf("bundleRelease"), listOf("assembleRelease"), listOf("releaseApk"), listOf("playBundle"), emptyList())) {
            val signing = assertIs<ReleaseSigning.Refused>(resolve(*bothSettings(), tasks = tasks, injected = injected), tasks.toString())
            assertContains(signing.problem, "android.injected.signing.store.file")
            assertNotNull(refusal(signing, "packageRelease"))
        }
    }

    // Whether the key fits the task.

    @Test
    fun `releaseApk takes no key but the release key`() {
        val others = mapOf(
            "the upload key" to (TestKeys.upload to "poctos-upload"),
            "another key of the same kind" to (TestKeys.otherRelease to "poctos"),
        )
        for ((name, key) in others) {
            val (file, alias) = key
            val signing = resolve(release.keystore to keystore.create(file).path, release.alias to alias)

            val problem = assertIs<ReleaseSigning.Refused>(signing, name).problem
            assertContains(problem, "releaseApk signs with the release key alone")
            assertEquals(problem, refusal(signing, "packageRelease", "releaseApk"), "stops before the first task")
        }
    }

    @Test
    fun `playBundle never takes the release key`() {
        // Also when the pinned certificate is one of RSA, as that of a fork may be.
        for ((file, alias, certificate) in listOf(
            Triple(TestKeys.release, "poctos", TestKeys.releaseCertificate),
            Triple(TestKeys.upload, "poctos-upload", TestKeys.certificate(TestKeys.upload, "poctos-upload")),
        )) {
            val settings = mapOf(upload.keystore to keystore.create(file).path, upload.alias to alias)
            val signing = ReleaseSigning.resolve(
                listOf("playBundle"),
                settings::get,
                emptySet(),
                home,
                project,
                releaseCertificate = certificate,
            )

            assertContains(assertIs<ReleaseSigning.Refused>(signing).problem, "holds the release key")
            assertNotNull(refusal(signing, "signReleaseBundle", "playBundle"))
        }
    }

    @Test
    fun `playBundle takes RSA of 2048 bits or more`() {
        for ((file, text) in listOf(TestKeys.ec to "EC.", TestKeys.shortRsa to "1024 bits.")) {
            val signing = resolve(upload.keystore to keystore.create(file).path, tasks = listOf("playBundle"))
            assertContains(assertIs<ReleaseSigning.Refused>(signing).problem, text)
        }
        assertIs<ReleaseSigning.Key>(resolve(upload.keystore to keystore.create(TestKeys.upload).path, tasks = listOf("playBundle")))
    }

    @Test
    fun `the pinned certificate is the one the documents name`() {
        assertTrue(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(ReleaseSigning.RELEASE_CERTIFICATE))
        for (document in listOf("SECURITY.md", "docs/RELEASING.md", ".github/workflows/verify-release.yml", "tools/sign-release.py")) {
            assertContains(File(repository, document).readText(), ReleaseSigning.RELEASE_CERTIFICATE)
        }
    }

    // How the build files use it. The rules above are worth nothing when the wiring goes past them.

    private val repository = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "SECURITY.md").isFile }

    /** The lines of a build file without the comments between them. */
    private fun codeLines(path: String): List<String> =
        File(repository, path).readLines().map { it.trim() }.filterNot { it.isEmpty() || it.startsWith("//") }

    /**
     * Every line of the app's build file that has to do with signing, in its order. AGP signs whatever has a `signingConfig`, so
     * only the release key may become one: with the upload key in it, the APK beside playBundle would be signed too. A change
     * here is a change to what signs what: compare it with docs/RELEASING.md.
     */
    @Test
    fun `the app's build file gives each key to its own task alone and stops what must not be signed`() {
        val signing = Regex("signing|releaseKey|uploadKey|whenReady|getByName\\(\"release\"\\)", RegexOption.IGNORE_CASE)
        val expected = """
            import io.github.johnnycube.poctos.buildlogic.ReleaseSigning
            val signing = ReleaseSigning.resolve(
            injected = providers.gradlePropertiesPrefixedBy(ReleaseSigning.INJECTED_SIGNING).get().keys,
            val releaseKey = (signing as? ReleaseSigning.Key)?.takeIf { it.use == ReleaseSigning.Use.RELEASE }
            val uploadKey = (signing as? ReleaseSigning.Key)?.takeIf { it.use == ReleaseSigning.Use.PLAY_UPLOAD }
            gradle.taskGraph.whenReady {
            ReleaseSigning.refusal(signing, allTasks.map { it.path }, project.path)?.let { throw GradleException(it) }
            signingConfigs {
            if (releaseKey != null) {
            storeFile = releaseKey.keystore
            storePassword = releaseKey.password
            keyAlias = releaseKey.alias
            keyPassword = releaseKey.password
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
            if (releaseKey != null) signingConfig = signingConfigs.getByName("release")
            initWith(getByName("release"))
            this.signingConfig = signingConfigs.getByName("debug")
            val release = extension.buildTypes.getByName("release")
            check(minified.applicationIdSuffix == ".minified" && minified.signingConfig?.name == "debug") {
            key.set(uploadKey)
            val signingProblem = (signing as? ReleaseSigning.Misconfigured)?.problem
            val checkSigning = tasks.register("checkReleaseSigning") {
            doLast { if (signingProblem != null) throw GradleException("${'$'}signingProblem See docs/RELEASING.md.") }
            tasks.matching { it.name == "packageRelease" }.configureEach { dependsOn(checkSigning) }
            val unsignedReason = (signing as? ReleaseSigning.Unsigned)?.reason ?: signingProblem
            val requireKey = tasks.register("requireReleaseKey") {
        """.trimIndent().lines()
        val found = codeLines("app-android/build.gradle.kts").filter(signing::containsMatchIn).filterNot { it.startsWith("description = ") }
        assertEquals(expected, found)
    }

    @Test
    fun `the names on the command line reach the rules as they are`() {
        assertContains(codeLines("app-android/build.gradle.kts"), "taskNames = gradle.startParameter.taskNames,")
    }

    /**
     * A library from a checkout is in no published file. CI builds the APK that is published, and playBundle the bundle.
     * settings.gradle.kts knows the tasks by name, as it runs before [ReleaseSigning].
     */
    @Test
    fun `neither CI nor a task that signs takes talos-kmp from a checkout`() {
        val tasks = Use.entries.joinToString { "\"${it.task}\"" }
        val lines = codeLines("settings.gradle.kts")
        val start = lines.indexOf("providers.gradleProperty(\"taloskmp.local\").orNull?.let { checkout ->")
        assertTrue(start >= 0, "settings.gradle.kts no longer reads taloskmp.local in this way")
        assertEquals("val ci = providers.environmentVariable(\"CI\").orNull.let { it != null && it != \"false\" }", lines[start + 1])
        assertEquals("if (ci || gradle.startParameter.taskNames.any { it.substringAfterLast(':') in setOf($tasks) }) {", lines[start + 2])
        assertTrue(lines[start + 3].startsWith("throw GradleException("), lines[start + 3])
        assertEquals(listOf("}", "includeBuild(checkout)"), lines.subList(start + 4, start + 6))
    }

    // What the build is about to run.

    private fun key(use: Use) = ReleaseSigning.Key(use, keystore, TestKeys.PASSWORD, use.defaultAlias)

    /** The command line is words: `help --task releaseApk` names the task and does not run it. */
    @Test
    fun `a key that was read stops a build that does not run its task`() {
        assertNull(refusal(key(release), "packageRelease", "requireReleaseKey", "releaseApk"))
        assertNull(refusal(key(upload), "packageRelease", "signReleaseBundle", "verifyBundleIsRelease", "playBundle"))

        val graphs = listOf(
            listOf(":help"),
            listOf("packageRelease", "assembleRelease", ":help"),
            listOf(":other:releaseApk", ":other:playBundle"),
            emptyList(),
        )
        for (use in Use.entries) {
            for (graph in graphs) {
                val refusal = assertNotNull(refusal(key(use), *graph.toTypedArray()), graph.toString())
                assertTrue(refusal.startsWith("Only the task ${use.task} signs"), refusal)
                assertFalse(refusal.contains(TestKeys.PASSWORD))
            }
        }
    }

    /** AGP signs a bundle with the key of the APK, so a bundle beside releaseApk would carry the release signature. */
    @Test
    fun `the release key stops a build that also makes a bundle`() {
        for (bundle in listOf("signReleaseBundle", "bundleRelease", "bundle", "playBundle", "packageReleaseBundle", "bundleMinified")) {
            assertContains(
                assertNotNull(refusal(key(release), bundle, "releaseApk"), bundle),
                "never a bundle, but this build also runs $bundle",
            )
        }
        // Tasks of an APK or of another module that only have the word in their name.
        assertNull(refusal(key(release), "bundleReleaseClassesToRuntimeJar", ":domain:bundleRelease", "releaseApk"))
    }

    @Test
    fun `the upload key stops a build that also runs releaseApk`() {
        assertContains(assertNotNull(refusal(key(upload), "releaseApk", "playBundle")), "One key per build")
    }

    /** An abbreviation reads no key, and a setting may be missing or broken. */
    @Test
    fun `playBundle without a key that fits stops before the first task`() {
        for (signing in listOf(
            ReleaseSigning.Unsigned("Named by an abbreviation."),
            ReleaseSigning.Misconfigured("No password."),
            resolve(tasks = listOf("plB")),
            resolve(tasks = listOf("playBundle")),
        )) {
            assertContains(assertNotNull(refusal(signing, "signReleaseBundle", "playBundle")), "playBundle needs the upload key.")
        }
    }

    @Test
    fun `a build without a key and without playBundle runs whatever its graph holds`() {
        for (signing in listOf(ReleaseSigning.Unsigned("No release keystore."), ReleaseSigning.Misconfigured("No password."))) {
            assertNull(refusal(signing, ":help"))
            // checkReleaseSigning and requireReleaseKey fail the tasks that need the key.
            assertNull(refusal(signing, "releaseApk", "signReleaseBundle"))
        }
    }

    @Test
    fun `a new name of AGP's bundle task does not go unnoticed`() {
        val signing = ReleaseSigning.Unsigned("")
        assertNull(refusal(signing, "signReleaseBundle", "verifyBundleIsRelease"))
        assertContains(assertNotNull(refusal(signing, "finishReleaseBundle", "verifyBundleIsRelease")), "AGP no longer makes the bundle")
    }

    // The settings, the same for both keys.

    @Test
    fun `without a keystore and without settings nothing is signed`() {
        for (use in Use.entries) {
            val signing = resolve(tasks = listOf(use.task))
            assertContains(assertIs<ReleaseSigning.Unsigned>(signing).reason, use.keystore)
        }
    }

    @Test
    fun `a keystore signs with the password file beside it and the default alias`() {
        for ((use, file) in listOf(release to TestKeys.release, upload to TestKeys.upload)) {
            keystore.create(file, "${TestKeys.PASSWORD}\n")

            val key = assertIs<ReleaseSigning.Key>(resolve(use.keystore to keystore.path, tasks = listOf(use.task)))

            assertEquals(keystore, key.keystore)
            assertEquals(TestKeys.PASSWORD, key.password)
            assertEquals(use.defaultAlias, key.alias)
        }
    }

    @Test
    fun `only the trailing line break of a password file is dropped`() {
        keystore.create(password = "${TestKeys.PASSWORD}\r\n")
        assertIs<ReleaseSigning.Key>(resolve(release.keystore to keystore.path))

        keystore.create(password = "${TestKeys.PASSWORD} \r\n")
        assertIs<ReleaseSigning.Misconfigured>(resolve(release.keystore to keystore.path))
    }

    @Test
    fun `settings override keystore, password file and alias`() {
        val other = File(project, "keys/other.p12").create(password = null)
        File(home, "pw.txt").create(TestKeys.PASSWORD)

        val key = assertIs<ReleaseSigning.Key>(
            resolve(release.keystore to "keys/other.p12", release.passwordFile to "~/pw.txt", release.alias to "POCTOS"),
        )

        assertEquals(other, key.keystore)
        assertEquals(TestKeys.PASSWORD, key.password)
        assertEquals("POCTOS", key.alias)
    }

    @Test
    fun `a password setting wins over every password file`() {
        keystore.create(password = "from-file")

        val key = assertIs<ReleaseSigning.Key>(resolve(release.keystore to keystore.path, release.password to TestKeys.PASSWORD))

        assertEquals(TestKeys.PASSWORD, key.password)
    }

    @Test
    fun `what cannot sign is a misconfiguration, not an unsigned file`() {
        for (use in Use.entries) {
            fun problem(vararg settings: Pair<String, String>) =
                assertIs<ReleaseSigning.Misconfigured>(resolve(*settings, tasks = listOf(use.task))).problem

            assertContains(problem(use.keystore to "/nowhere/release.jks"), "/nowhere/release.jks")
            assertContains(problem(use.password to "s3cret"), "${use.keystore} is not")
            keystore.create(password = null)
            File(keystore.path + ".password").delete()
            assertContains(problem(use.keystore to keystore.path), "has no password")
            File(keystore.path + ".password").create("\n")
            assertContains(problem(use.keystore to keystore.path), "is empty")
            File(keystore.path + ".password").create("wrong-password")
            assertContains(problem(use.keystore to keystore.path), "cannot be used")
            File(keystore.path + ".password").create(TestKeys.PASSWORD)
            assertContains(problem(use.keystore to keystore.path, use.alias to "nobody"), "alias nobody")
            keystore.create("no keystore")
            assertContains(problem(use.keystore to keystore.path), "no PKCS12 keystore")
        }
    }

    @Test
    fun `a password file that cannot be read is a misconfiguration that names the file and nothing else`() {
        keystore.create()

        val signing = ReleaseSigning.resolve(
            taskNames = listOf("releaseApk"),
            setting = mapOf(release.keystore to keystore.path)::get,
            injected = emptySet(),
            userHome = home,
            baseDir = project,
            readText = { file -> throw FileNotFoundException("$file (Permission denied)") },
        )

        assertEquals(ReleaseSigning.Misconfigured("The password file $keystore.password cannot be read."), signing)
    }

    @Test
    fun `blank settings count as not set`() {
        assertIs<ReleaseSigning.Unsigned>(resolve(release.keystore to " ", release.password to ""))
    }

    @Test
    fun `no message names the password`() {
        keystore.create()
        val secret = TestKeys.PASSWORD
        val other = File(home, "upload.jks").create(TestKeys.upload)

        for (signing in listOf(
            resolve(release.keystore to keystore.path),
            resolve(release.keystore to "/nowhere", release.password to secret),
            resolve(release.keystore to keystore.path, release.password to secret, release.alias to "nobody"),
            resolve(release.keystore to other.path, release.password to secret, release.alias to "poctos-upload"),
            resolve(upload.keystore to keystore.path, upload.password to secret, upload.alias to "poctos", tasks = listOf("playBundle")),
        )) {
            assertFalse(signing.toString().contains(secret), signing.toString())
        }
    }
}
