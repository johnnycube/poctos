package io.github.johnnycube.poctos.ui.time

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** "Time to take action" in Android's accessibility settings, which a message that goes by itself follows. */
@OptIn(ExperimentalTestApi::class)
class RecommendedTimeoutTest {
    private fun timeout(shown: Duration, manager: AccessibilityManager?): Duration {
        var found = Duration.ZERO
        runComposeUiTest(testTimeout = 5.minutes) {
            setContent { CompositionLocalProvider(LocalAccessibilityManager provides manager) { found = recommendedTimeout(shown) } }
            waitForIdle()
        }
        return found
    }

    /** As Android answers: it keeps a time for what is only read and one for what has controls, and gives the longer one asked for. */
    private fun setTo(reading: Long, controls: Long = reading) = object : AccessibilityManager {
        override fun calculateRecommendedTimeoutMillis(
            originalTimeoutMillis: Long,
            containsIcons: Boolean,
            containsText: Boolean,
            containsControls: Boolean,
        ): Long = maxOf(originalTimeoutMillis, if (containsText) reading else 0, if (containsControls) controls else 0)
    }

    @Test
    fun aMessageStaysAsLongAsTheSettingAsks() = assertEquals(2.minutes, timeout(10.seconds, setTo(120_000)))

    /** The setting is one for the user; which of Android's two times it sets is Android's matter. */
    @Test
    fun eitherOfAndroidsTwoTimesCounts() {
        assertEquals(2.minutes, timeout(10.seconds, setTo(reading = 120_000, controls = 0)))
        assertEquals(2.minutes, timeout(10.seconds, setTo(reading = 0, controls = 120_000)))
    }

    @Test
    fun withoutASettingItKeepsItsOwnTime() {
        assertEquals(10.seconds, timeout(10.seconds, setTo(0)))
        assertEquals(10.seconds, timeout(10.seconds, null))
    }
}
