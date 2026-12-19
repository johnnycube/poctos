package io.github.johnnycube.poctos.ui.time

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class AgeWordsTest {
    /** The steps of [formatAge], in words that fit a sentence. */
    @Test
    fun anAgeReadsInASentence() = runComposeUiTest(testTimeout = 5.minutes) {
        val ages = mapOf(
            59.seconds to "just now",
            60.seconds to "1 min ago",
            59.minutes + 59.seconds to "59 min ago",
            1.hours to "1 hour ago",
            23.hours to "23 hours ago",
            1.days to "1 day ago",
            41.days to "41 days ago",
            365.days to "1 year ago",
            800.days to "2 years ago",
        )
        setContent { Column { ages.keys.forEach { Text(ageAgo(it)) } } }

        ages.values.forEach { onNodeWithText(it).assertExists() }
    }
}
