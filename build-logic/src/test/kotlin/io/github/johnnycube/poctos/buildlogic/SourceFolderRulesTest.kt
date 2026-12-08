package io.github.johnnycube.poctos.buildlogic

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The same in pock8s and poctos. */
class SourceFolderRulesTest {
    private val module = File("/repo/feature-a")

    private fun refusal(path: String) = SourceFolderRules.refusal(module, File(path))

    @Test
    fun `the main sets of the module are read`() {
        listOf(
            "/repo/feature-a/src/commonMain/kotlin/A.kt",
            "/repo/feature-a/src/desktopMain/kotlin/io/A.kt",
            "/repo/feature-a/src/androidMain/java/A.java",
            "/repo/feature-a/src/main/kotlin/A.kt",
            "/repo/feature-a/src/release/kotlin/A.kt",
            "/repo/feature-a/src/minified/kotlin/A.kt",
            "/repo/feature-a/extra/A.kt",
        ).forEach { assertEquals(null, refusal(it), it) }
    }

    @Test
    fun `a test-named set, a skipped folder, the build output and other modules are refused`() {
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/sneakTest/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/commonTest/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/testDebug/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/test/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/testFixtures/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/src/sneakTestFixtures/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-a/extra/src/sneakTest/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/.kotlin/sneak/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/.gradle/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/src/commonMain/build/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/src/commonMain/kotlin/build/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/node_modules/a/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/build-logic/A.kt"))
        assertEquals("in the build output", refusal("/repo/feature-a/build/sneak/kotlin/A.kt"))
        assertEquals("in the build output", refusal("/repo/feature-a/build/generated/ksp/A.kt"))
        assertEquals("outside the module", refusal("/repo/domain/src/commonMain/kotlin/A.kt"))
        assertEquals("outside the module", refusal("/tmp/sneak/A.kt"))
        assertEquals("outside the module", refusal("/repo/feature-a/../domain/src/commonMain/kotlin/A.kt"))
    }

    @Test
    fun `a folder named build is refused anywhere`() {
        assertEquals("in a folder the scans skip", refusal("/repo/feature-a/src/build/kotlin/A.kt"))
    }

    @Test
    fun `generated code is read only from the generators listed, for main sets`() {
        listOf(
            "/repo/feature-a/build/generated/compose/resourceGenerator/kotlin/commonMainResourceAccessors/A.kt",
            "/repo/feature-a/build/generated/compose/resourceGenerator/kotlin/androidMainResourceCollectors/io/A.kt",
            "/repo/feature-a/build/generated/compose/resourceGenerator/kotlin/commonResClass/A.kt",
            "/repo/feature-a/build/generated/sqldelight/code/Database/commonMain/A.kt",
        ).forEach { assertEquals(null, refusal(it), it) }
        assertEquals(
            "in a test source set's generated code",
            refusal("/repo/feature-a/build/generated/compose/resourceGenerator/kotlin/desktopTestResourceAccessors/A.kt"),
        )
        assertEquals("in a test source set's generated code", refusal("/repo/feature-a/build/generated/sqldelight/code/Db/commonTest/A.kt"))
        assertEquals(
            "in the build output",
            refusal("/repo/feature-a/build/generated/compose/resourceGenerator/kotlin/commonResClassSneak/A.kt"),
        )
        assertEquals("in the build output", refusal("/repo/feature-a/build/generated/sneak/kotlin/A.kt"))
    }

    @Test
    fun `a module that compiles code but read nothing fails`() {
        assertEquals(
            listOf("nothing read: the check was fed no compilation"),
            SourceFolderRules.violations(module, emptyMap(), compilesCode = true),
        )
        assertEquals(
            listOf("nothing read: the check was fed no compilation"),
            SourceFolderRules.violations(module, mapOf("jvm main" to emptyList()), compilesCode = true),
        )
        assertEquals(emptyList(), SourceFolderRules.violations(module, emptyMap(), compilesCode = false))
    }

    /** Every file under a folder read is judged, not the folder's name: a `build` or a test set inside a main folder fails. */
    @Test
    fun `violations judge every file under the folders read and name the reader`() {
        val repository = createTempDirectory("source-folders").toFile().canonicalFile
        try {
            val dir = repository.resolve("feature-a")
            listOf("src/jvmMain/kotlin/A.kt", "src/jvmMain/kotlin/build/B.kt", "src/sneakTest/kotlin/C.kt", "src/jvmMain/resources/D.txt")
                .forEach { dir.resolve(it).apply { parentFile.mkdirs() }.writeText("") }
            val read = mapOf("jvm main" to listOf(dir.resolve("src/jvmMain/kotlin").path, dir.resolve("src/sneakTest/kotlin").path))
            assertEquals(
                listOf(
                    "jvm main compiles ${dir.resolve("src/jvmMain/kotlin/build/B.kt").path}: in a folder the scans skip",
                    "jvm main compiles ${dir.resolve("src/sneakTest/kotlin/C.kt").path}: in a test source set's folder",
                ),
                SourceFolderRules.violations(dir, read),
            )
            val compiled = SourceFolderRules.compiled(read.values.flatten().map(::File) + dir.resolve("src/jvmMain/kotlin/A.kt"))
            assertEquals(
                listOf("src/jvmMain/kotlin/A.kt", "src/jvmMain/kotlin/build/B.kt", "src/sneakTest/kotlin/C.kt"),
                compiled.map { it.relativeTo(dir).invariantSeparatorsPath },
            )
            assertTrue(Regex("""3 files, sha256 [0-9a-f]{64}""").matches(SourceFolderRules.fingerprint(compiled)))
        } finally {
            repository.deleteRecursively()
        }
    }

    @Test
    fun `the fingerprint changes with the files`() {
        val one = SourceFolderRules.fingerprint(listOf(File("/repo/a/A.kt")))
        assertEquals(
            "1 files, sha256 " + java.security.MessageDigest.getInstance("SHA-256").digest("/repo/a/A.kt\n".toByteArray())
                .joinToString("") { "%02x".format(it) },
            one,
        )
        assertTrue(one != SourceFolderRules.fingerprint(listOf(File("/repo/a/A.kt"), File("/repo/a/B.kt"))))
    }

    @Test
    fun `test-named sets`() {
        listOf("test", "testDebug", "testFixtures", "commonTest", "sneakTestFixtures", "androidUnitTest")
            .forEach { assertTrue(SourceFolderRules.isTestNamed(it), it) }
        listOf("main", "commonMain", "release", "minified", "latest").forEach { assertTrue(!SourceFolderRules.isTestNamed(it), it) }
    }
}
