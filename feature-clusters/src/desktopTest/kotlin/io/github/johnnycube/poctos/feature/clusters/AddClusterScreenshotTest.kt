package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import kotlin.test.Test

class AddClusterScreenshotTest {
    @Test
    fun source() = ScreenshotMatrix.capture("add-source") { AddClusterScreen(AddClusterSamples.source, {}, {}, {}) }

    @Test
    fun sourceFailed() = ScreenshotMatrix.capture("add-source-failed") { AddClusterScreen(AddClusterSamples.sourceFailed, {}, {}, {}) }

    @Test
    fun contexts() = ScreenshotMatrix.capture("add-contexts", height = 1100) { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }

    @Test
    fun reviewReader() = ScreenshotMatrix.capture("add-review-reader") { AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {}) }

    /**
     * The CA fingerprint on the narrowest common phone, 320 dp, at the normal and at twice the font size: two halves of
     * eight groups, a half wrapping between groups where it must, never inside one.
     */
    @Test
    fun reviewOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("add-review-narrow", phone, ScreenshotTheme.entries, height = 760, width = 320) {
            AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
        }
        ScreenshotMatrix.capture("add-review-narrow-large-font", phone, height = 1500, width = 320) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
            }
        }
    }

    /** The admin warning, an operator with non-blocking issues, and a certificate without any Talos role. */
    @Test
    fun reviewMixed() = ScreenshotMatrix.capture("add-review-mixed", height = 2000) {
        AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
    }
}
