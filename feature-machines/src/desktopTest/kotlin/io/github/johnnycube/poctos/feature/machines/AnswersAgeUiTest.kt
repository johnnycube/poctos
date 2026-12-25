package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** How old the answers are, said from a minute on, where nothing moves for it. */
@OptIn(ExperimentalTestApi::class)
class AnswersAgeUiTest {
    private val clock = TestTimeSource()
    private var members by mutableStateOf(MachineSamples.membersBridge.copy(answeredAt = clock.markNow()))

    private fun shown(width: Int, font: Float = 1f, block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 900) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                PoctosTheme { MembersScreen(members, {}) }
            }
        }
        waitForIdle()
        block()
    }

    private fun ComposeUiTest.pass(time: Duration) {
        clock += time
        mainClock.advanceTimeBy(6_000)
        waitForIdle()
    }

    private fun ComposeUiTest.listTop() = onNodeWithTag(MembersTags.LIST).getUnclippedBoundsInRoot().top

    @Test
    fun theAgeComesAfterAMinuteAndTheListStaysWhereItIs() {
        for ((width, font) in listOf(320 to 1f, 400 to 1f, 400 to 2f, 1100 to 1f)) {
            members = members.copy(answeredAt = clock.markNow())
            shown(width, font) {
                val top = listTop()
                pass(50.seconds)
                onNodeWithTag(ANSWERS_AGE_TAG).assertDoesNotExist()
                pass(10.seconds)
                onNodeWithTag(ANSWERS_AGE_TAG).assertIsDisplayed().assertTextEquals("Answers from 1 min ago")
                onNodeWithTag(ANSWERS_AGE_TAG).assertContentDescriptionEquals("Answers from 1 minute ago")
                assertEquals(top, listTop(), "$width dp, font $font")
                pass(11.minutes)
                onNodeWithTag(ANSWERS_AGE_TAG).assertTextEquals("Answers from 12 min ago")
                pass(30.hours)
                onNodeWithTag(ANSWERS_AGE_TAG).assertTextEquals("Answers from 1 day ago")
                assertEquals(top, listTop(), "$width dp, font $font")
                members = members.copy(answeredAt = clock.markNow())
                pass(Duration.ZERO)
                onNodeWithTag(ANSWERS_AGE_TAG).assertDoesNotExist()
                assertEquals(top, listTop(), "$width dp, font $font")
            }
        }
    }

    /** It is there for a reader who looks, and never said by itself. */
    @Test
    fun theAgeIsNoNews() = shown(400) {
        pass(2.minutes)
        assertNull(onNodeWithTag(ANSWERS_AGE_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    /** After a refresh that failed the age is that of the last answers, beside the line that says so. */
    @Test
    fun aFailedRefreshKeepsTheAge() = shown(400) {
        pass(12.minutes)
        members = members.copy(failure = TalosFailure.Timeout)
        waitForIdle()
        onNodeWithTag(MembersTags.REFRESH_FAILED).assertIsDisplayed()
        onNodeWithTag(ANSWERS_AGE_TAG).assertIsDisplayed().assertTextEquals("Answers from 12 min ago")
    }
}
