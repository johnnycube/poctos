package io.github.johnnycube.poctos.ui.keys

import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The guide's table has the app's keys, in the app's words and order. Gradle runs a test in its module's directory. */
class KeyboardGuideTest {
    private val guide = File("../site/content/docs/keyboard.md").readLines()
        .filter { it.startsWith("| `") }
        .map { row -> row.split('|').map(String::trim).let { it[1] to it[2] } }

    @Test
    fun theGuideHasTheAppsKeys() {
        val app = mutableMapOf<AppKey, String>()
        runDesktopComposeUiTest { setContent { AppKey.entries.forEach { app[it] = it.label() } } }
        val single = AppKey.entries.filter { it.cluster == 0 }.map { "`${it.shown()}`" to app.getValue(it) }
        val first = AppKey.clusters.first()
        val last = AppKey.clusters.last()
        val clusters = "`${first.shown()}` to `${last.shown()}`" to "${app.getValue(first)} to ${last.cluster}"
        assertEquals((single.dropLast(1) + clusters + single.last()), guide)
    }

    private fun AppKey.shown(): String {
        val name = when (this) {
            AppKey.FILTER -> "/"
            AppKey.REFRESH -> "R"
            AppKey.PREVIOUS_MACHINE -> "Up"
            AppKey.NEXT_MACHINE -> "Down"
            AppKey.BACK -> "Esc"
            else -> cluster.toString()
        }
        return if (ctrl) "Ctrl+$name" else name
    }
}
