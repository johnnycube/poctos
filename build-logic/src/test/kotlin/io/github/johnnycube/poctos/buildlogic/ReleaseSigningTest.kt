package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReleaseSigningTest {
    private val home: File = Files.createTempDirectory("home").toFile()
    private val project: File = Files.createTempDirectory("project").toFile()
    private val defaultKeystore = File(home, "keys/poctos/release.jks")

    private fun resolve(vararg settings: Pair<String, String>) =
        ReleaseSigning.resolve(setting = settings.toMap()::get, userHome = home, baseDir = project)

    private fun File.create(content: String = "keystore"): File = apply {
        parentFile.mkdirs()
        writeText(content)
    }

    @Test
    fun `without a keystore and without settings the release is unsigned`() {
        val signing = resolve()

        assertIs<ReleaseSigning.Unsigned>(signing)
        assertTrue(signing.reason.contains(defaultKeystore.path))
    }

    @Test
    fun `the default keystore signs with the password file beside it and the default alias`() {
        defaultKeystore.create()
        File(defaultKeystore.path + ".password").create("s3cret\n")

        val key = assertIs<ReleaseSigning.Key>(resolve())

        assertEquals(defaultKeystore, key.keystore)
        assertEquals("s3cret", key.password)
        assertEquals("poctos", key.alias)
    }

    @Test
    fun `only the trailing line break of a password file is dropped`() {
        defaultKeystore.create()
        File(defaultKeystore.path + ".password").create(" pass word \r\n")

        assertEquals(" pass word ", assertIs<ReleaseSigning.Key>(resolve()).password)
    }

    @Test
    fun `settings override keystore, password file and alias`() {
        val keystore = File(project, "keys/other.p12").create()
        File(home, "pw.txt").create("from-file")

        val key = assertIs<ReleaseSigning.Key>(
            resolve(
                ReleaseSigning.KEYSTORE to "keys/other.p12",
                ReleaseSigning.PASSWORD_FILE to "~/pw.txt",
                ReleaseSigning.KEY_ALIAS to "other",
            ),
        )

        assertEquals(keystore, key.keystore)
        assertEquals("from-file", key.password)
        assertEquals("other", key.alias)
    }

    @Test
    fun `a password setting wins over every password file`() {
        defaultKeystore.create()
        File(defaultKeystore.path + ".password").create("from-file")

        val key = assertIs<ReleaseSigning.Key>(resolve(ReleaseSigning.PASSWORD to "from-setting"))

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
        defaultKeystore.create()

        assertIs<ReleaseSigning.Misconfigured>(resolve())
    }

    @Test
    fun `an empty password file is a misconfiguration`() {
        defaultKeystore.create()
        File(defaultKeystore.path + ".password").create("\n")

        assertIs<ReleaseSigning.Misconfigured>(resolve())
    }

    @Test
    fun `blank settings count as not set`() {
        assertIs<ReleaseSigning.Unsigned>(resolve(ReleaseSigning.KEYSTORE to " ", ReleaseSigning.PASSWORD to ""))
    }

    @Test
    fun `no message names the password`() {
        defaultKeystore.create()
        File(defaultKeystore.path + ".password").create("s3cret")

        val key = resolve()

        assertFalse(key.toString().contains("s3cret"))
        assertFalse(resolve(ReleaseSigning.KEYSTORE to "/nowhere", ReleaseSigning.PASSWORD to "s3cret").toString().contains("s3cret"))
    }
}
