package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseSigningTest {
    private val home: File = Files.createTempDirectory("home").toFile()
    private val project: File = Files.createTempDirectory("project").toFile()
    private val keystore = File(home, "keys/release.jks")

    private fun resolve(vararg settings: Pair<String, String>) =
        ReleaseSigning.resolve(requested = true, setting = settings.toMap()::get, userHome = home, baseDir = project)

    @Test
    fun `only the task releaseApk asks for the key, by its whole name`() {
        assertTrue(ReleaseSigning.requested(listOf("releaseApk")))
        assertTrue(ReleaseSigning.requested(listOf("clean", "build", ":app-android:releaseApk")))

        val others = listOf(
            "build", "check", "assemble", "assembleRelease", ":app-android:assembleRelease", "packageRelease", "verifyMinifiedIsRelease",
            // Gradle would run releaseApk for an abbreviation. The key stays closed, and releaseApk fails for want of it.
            "relApk", "rA", "releaseAp", "releaseapk", "releaseApkAgain", ":releaseApk:build",
        )
        for (other in others) assertFalse(ReleaseSigning.requested(listOf("clean", other)), other)
        assertFalse(ReleaseSigning.requested(emptyList()))
    }

    @Test
    fun `an invocation that does not ask for the key reads no setting and no file`() {
        keystore.create()
        File(keystore.path + ".password").create("s3cret\n")

        val signing = ReleaseSigning.resolve(
            requested = false,
            setting = { name -> error("read the setting $name") },
            userHome = home,
            baseDir = project,
            readText = { file -> error("read $file") },
        )

        assertEquals(ReleaseSigning.Unsigned("Only the task releaseApk, named in full, signs."), signing)
    }

    @Test
    fun `broken settings do not disturb an invocation that does not ask for the key`() {
        val signing = ReleaseSigning.resolve(
            requested = false,
            setting = mapOf(ReleaseSigning.KEYSTORE to "missing.jks")::get,
            userHome = home,
            baseDir = project,
        )

        assertIs<ReleaseSigning.Unsigned>(signing)
    }

    private fun File.create(content: String = "keystore"): File = apply {
        parentFile.mkdirs()
        writeText(content)
    }

    @Test
    fun `without a keystore and without settings the release is unsigned`() {
        val signing = resolve()

        assertIs<ReleaseSigning.Unsigned>(signing)
        assertTrue(signing.reason.contains(ReleaseSigning.KEYSTORE))
    }

    @Test
    fun `a keystore signs with the password file beside it and the default alias`() {
        keystore.create()
        File(keystore.path + ".password").create("s3cret\n")

        val key = assertIs<ReleaseSigning.Key>(resolve(ReleaseSigning.KEYSTORE to keystore.path))

        assertEquals(keystore, key.keystore)
        assertEquals("s3cret", key.password)
        assertEquals("poctos", key.alias)
    }

    @Test
    fun `only the trailing line break of a password file is dropped`() {
        keystore.create()
        File(keystore.path + ".password").create(" pass word \r\n")

        assertEquals(" pass word ", assertIs<ReleaseSigning.Key>(resolve(ReleaseSigning.KEYSTORE to keystore.path)).password)
    }

    @Test
    fun `settings override keystore, password file and alias`() {
        val other = File(project, "keys/other.p12").create()
        File(home, "pw.txt").create("from-file")

        val key = assertIs<ReleaseSigning.Key>(
            resolve(
                ReleaseSigning.KEYSTORE to "keys/other.p12",
                ReleaseSigning.PASSWORD_FILE to "~/pw.txt",
                ReleaseSigning.KEY_ALIAS to "other",
            ),
        )

        assertEquals(other, key.keystore)
        assertEquals("from-file", key.password)
        assertEquals("other", key.alias)
    }

    @Test
    fun `a password setting wins over every password file`() {
        keystore.create()
        File(keystore.path + ".password").create("from-file")

        val key = assertIs<ReleaseSigning.Key>(resolve(ReleaseSigning.KEYSTORE to keystore.path, ReleaseSigning.PASSWORD to "from-setting"))

        assertEquals("from-setting", key.password)
    }

    @Test
    fun `a configured keystore that does not exist is a misconfiguration, not an unsigned release`() {
        val signing = resolve(ReleaseSigning.KEYSTORE to "/nowhere/release.jks")

        assertIs<ReleaseSigning.Misconfigured>(signing)
        assertTrue(signing.problem.contains("/nowhere/release.jks"))
    }

    @Test
    fun `a password without a keystore is a misconfiguration`() {
        assertIs<ReleaseSigning.Misconfigured>(resolve(ReleaseSigning.PASSWORD to "s3cret"))
    }

    @Test
    fun `a keystore without a password is a misconfiguration`() {
        keystore.create()

        assertIs<ReleaseSigning.Misconfigured>(resolve(ReleaseSigning.KEYSTORE to keystore.path))
    }

    @Test
    fun `an empty password file is a misconfiguration`() {
        keystore.create()
        File(keystore.path + ".password").create("\n")

        assertIs<ReleaseSigning.Misconfigured>(resolve(ReleaseSigning.KEYSTORE to keystore.path))
    }

    @Test
    fun `a password file that cannot be read is a misconfiguration that names the file and nothing else`() {
        keystore.create()
        val passwordFile = File(keystore.path + ".password").create("s3cret")

        val signing = ReleaseSigning.resolve(
            requested = true,
            setting = mapOf(ReleaseSigning.KEYSTORE to keystore.path)::get,
            userHome = home,
            baseDir = project,
            readText = { file -> throw FileNotFoundException("$file (Permission denied)") },
        )

        assertEquals(ReleaseSigning.Misconfigured("The password file $passwordFile cannot be read."), signing)
    }

    /** The command line is words: `help --task releaseApk` names the task and does not run it. */
    @Test
    fun `a key that was read stops a build that does not run releaseApk`() {
        val key = ReleaseSigning.Key(keystore, "s3cret", "poctos")
        val task = ":app-android:releaseApk"

        assertNull(ReleaseSigning.refusal(key, listOf(":app-android:packageRelease", ":app-android:requireReleaseKey", task), task))

        val graphs = listOf(
            listOf(":help"),
            listOf(":app-android:packageRelease", ":app-android:assembleRelease", ":help"),
            listOf(":other:releaseApk"),
            emptyList(),
        )
        for (graph in graphs) {
            val refusal = assertNotNull(ReleaseSigning.refusal(key, graph, task), graph.toString())
            assertTrue(refusal.startsWith("Only the task releaseApk signs"), refusal)
            assertFalse(refusal.contains("s3cret"))
        }
    }

    @Test
    fun `a build without the key runs whatever its graph holds`() {
        val task = ":app-android:releaseApk"

        assertNull(ReleaseSigning.refusal(ReleaseSigning.Unsigned("No release keystore."), listOf(":help"), task))
        // checkReleaseSigning and requireReleaseKey fail the tasks that need the key; help on them still works.
        assertNull(ReleaseSigning.refusal(ReleaseSigning.Misconfigured("No password."), listOf(":help"), task))
    }

    @Test
    fun `blank settings count as not set`() {
        assertIs<ReleaseSigning.Unsigned>(resolve(ReleaseSigning.KEYSTORE to " ", ReleaseSigning.PASSWORD to ""))
    }

    @Test
    fun `no message names the password`() {
        keystore.create()
        File(keystore.path + ".password").create("s3cret")

        val key = assertIs<ReleaseSigning.Key>(resolve(ReleaseSigning.KEYSTORE to keystore.path))

        assertFalse(key.toString().contains("s3cret"))
        assertFalse(resolve(ReleaseSigning.KEYSTORE to "/nowhere", ReleaseSigning.PASSWORD to "s3cret").toString().contains("s3cret"))
    }
}
