package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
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

    /** The admin warning, an operator with non-blocking issues, and a certificate without any Talos role. */
    @Test
    fun reviewMixed() = ScreenshotMatrix.capture("add-review-mixed", height = 2000) {
        AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
    }
}
