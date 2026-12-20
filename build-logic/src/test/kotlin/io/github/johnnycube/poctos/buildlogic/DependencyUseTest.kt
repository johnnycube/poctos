package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class DependencyUseTest {
    private val declared = mapOf("a:used" to listOf("/x/used.jar"), "a:idle" to listOf("/x/idle.jar"), "a:nofile" to emptyList())

    @Test
    fun `what jdeps prints is read as the files that are named`() {
        assertEquals(setOf("/x/used.jar", "not found"), DependencyUse.targets("classes -> /x/used.jar\nclasses -> not found\n\n"))
    }

    @Test
    fun `a declared dependency that nothing names is reported, unless it is accepted`() {
        assertEquals(
            listOf("a:idle is declared and not used.", "a:nofile is declared and not used."),
            DependencyUse.problems(declared, setOf("/x/used.jar"), emptySet()),
        )
        assertEquals(emptyList(), DependencyUse.problems(declared, setOf("/x/used.jar"), setOf("a:idle", "a:no*")))
    }

    @Test
    fun `an accepted one that is used is reported too, so the list keeps nothing old`() {
        val problems = DependencyUse.problems(declared, setOf("/x/used.jar", "/x/idle.jar"), setOf("a:idle", "a:nofile"))
        assertEquals(listOf("a:idle is accepted as unused, but it is used or no longer declared: take it off the list."), problems)
    }

    @Test
    fun `a library without classes is seen as such, and what is not built yet is not judged`() {
        val folder = createTempDirectory().toFile()
        fun jar(entry: String) = File(folder, "$entry.jar".replace('/', '-')).also { file ->
            ZipOutputStream(file.outputStream()).use { zip -> zip.putNextEntry(ZipEntry(entry)) }
        }
        assertEquals(true, DependencyUse.holdsClasses(jar("a/B.class")))
        assertEquals(true, DependencyUse.holdsClasses(jar("a/OTR.class")))
        assertEquals(false, DependencyUse.holdsClasses(jar("a/R.class")))
        assertEquals(false, DependencyUse.holdsClasses(jar("a/R${'$'}id.class")))
        assertEquals(false, DependencyUse.holdsClasses(jar("META-INF/MANIFEST.MF")))
        assertEquals(true, DependencyUse.holdsClasses(File(folder, "later.jar")))
        folder.deleteRecursively()
    }
}
