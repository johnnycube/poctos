package io.github.johnnycube.poctos.buildlogic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class SourceFolderRulesTest {
    private val module = File("/repo/feature-machines")

    private fun refusal(path: String) = SourceFolderRules.refusal(module, File(path))

    @Test
    fun `the main sets of the module are read`() {
        listOf(
            "/repo/feature-machines/src/commonMain/kotlin",
            "/repo/feature-machines/src/desktopMain/kotlin/io/A.kt",
            "/repo/feature-machines/src/androidMain/java",
            "/repo/feature-machines/src/release/kotlin",
            "/repo/feature-machines/src/minified/kotlin",
            "/repo/feature-machines/extra",
        ).forEach { assertEquals(null, refusal(it), it) }
    }

    @Test
    fun `a test-named set, a skipped folder, the build output and other modules are refused`() {
        assertEquals("in a test source set's folder", refusal("/repo/feature-machines/src/sneakTest/kotlin"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-machines/src/commonTest/kotlin/A.kt"))
        assertEquals("in a test source set's folder", refusal("/repo/feature-machines/src/testDebug/kotlin"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-machines/.kotlin/sneak"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-machines/src/commonMain/build/A.kt"))
        assertEquals("in a folder the scans skip", refusal("/repo/feature-machines/node_modules/a"))
        assertEquals("in the build output", refusal("/repo/feature-machines/build/sneak/kotlin"))
        assertEquals("outside the module", refusal("/repo/domain/src/commonMain/kotlin"))
        assertEquals("outside the module", refusal("/tmp/sneak"))
        assertEquals("outside the module", refusal("/repo/feature-machines/../domain/src/commonMain/kotlin"))
    }

    @Test
    fun `generated code is read only from the generators listed, for main sets`() {
        listOf(
            "/repo/feature-machines/build/generated/compose/resourceGenerator/kotlin/commonMainResourceAccessors",
            "/repo/feature-machines/build/generated/compose/resourceGenerator/kotlin/androidMainResourceCollectors/io/A.kt",
            "/repo/feature-machines/build/generated/compose/resourceGenerator/kotlin/commonResClass",
            "/repo/feature-machines/build/generated/sqldelight/code/PoctosDatabase/commonMain",
        ).forEach { assertEquals(null, refusal(it), it) }
        assertEquals(
            "in a test source set's generated code",
            refusal("/repo/feature-machines/build/generated/compose/resourceGenerator/kotlin/desktopTestResourceAccessors"),
        )
        assertEquals(
            "in a test source set's generated code",
            refusal("/repo/feature-machines/build/generated/sqldelight/code/Db/commonTest"),
        )
        assertEquals(
            "in the build output",
            refusal("/repo/feature-machines/build/generated/compose/resourceGenerator/kotlin/commonResClassSneak"),
        )
        assertEquals("in the build output", refusal("/repo/feature-machines/build/generated/sneak/kotlin"))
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

    @Test
    fun `a folder named build is refused anywhere`() {
        assertEquals("in a folder the scans skip", refusal("/repo/feature-machines/src/build/kotlin/A.kt"))
    }

    @Test
    fun `violations name the reader and the path`() {
        assertEquals(
            listOf("jvm main reads /repo/feature-machines/src/sneakTest/kotlin: in a test source set's folder"),
            SourceFolderRules.violations(
                module,
                mapOf("jvm main" to listOf("/repo/feature-machines/src/jvmMain/kotlin", "/repo/feature-machines/src/sneakTest/kotlin")),
            ),
        )
    }
}
