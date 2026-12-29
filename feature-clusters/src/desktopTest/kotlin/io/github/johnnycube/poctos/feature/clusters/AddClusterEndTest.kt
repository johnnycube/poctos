package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.assertRoomForTheTaskbar
import io.github.johnnycube.poctos.ui.testing.assertScrollsBesideItsText
import kotlin.test.Test

class AddClusterEndTest {
    @Test
    fun theEndOfAnImportScrollsClearOfAFloatingTaskbar() = assertRoomForTheTaskbar(hasScrollAction(), least = 12.dp) {
        AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
    }

    /** Its lines are narrower than a tablet's window, but all of the pane scrolls it. */
    @Test
    fun aSwipeBesideAnImportScrollsIt() =
        assertScrollsBesideItsText(hasScrollAction()) { AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {}) }
}
