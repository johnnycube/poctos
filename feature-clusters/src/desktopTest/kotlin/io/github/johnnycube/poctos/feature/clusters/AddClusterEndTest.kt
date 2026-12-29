package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.assertRoomForTheTaskbar
import kotlin.test.Test

class AddClusterEndTest {
    @Test
    fun theEndOfAnImportScrollsClearOfAFloatingTaskbar() = assertRoomForTheTaskbar(hasScrollAction(), least = 12.dp) {
        AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
    }
}
