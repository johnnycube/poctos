package io.github.johnnycube.poctos.ui.icons

import androidx.compose.ui.graphics.vector.VectorPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InfoIconTest {
    @Test
    fun infoIsAStrokedCircleWithAnIOnTheSharedGrid() {
        val icon = PoctosIcons.Info
        assertEquals(24f, icon.viewportWidth)
        assertEquals(24f, icon.viewportHeight)
        val paths = (0 until icon.root.size).map { icon.root[it] }.filterIsInstance<VectorPath>()
        assertEquals(3, paths.size, "circle, stem and dot")
        assertTrue(paths.all { it.stroke != null && it.fill == null }, "outlined like every other navigation icon")
    }
}
