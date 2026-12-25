package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.answers_from
import io.github.johnnycube.poctos.ui.layout.TitleNote
import io.github.johnnycube.poctos.ui.spoken.spokenAgo
import io.github.johnnycube.poctos.ui.spoken.spokenAs
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.time.ageAgo
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

const val ANSWERS_AGE_TAG = "answers-age"

/**
 * How old a screen's answers are, under its title, from a minute on: without "Every 30 s" a list left open says "Ready" for hours,
 * as if it had just been asked. [answeredAt] is when the last answer came, on the clock that counts the device's sleep.
 *
 * Its room is that of the longest age, so the list below never moves when the line comes or its words grow. Not a live region: a
 * screen reader comes to it after the title, and is not told every minute that nothing happened.
 */
@Composable
internal fun answersAge(answeredAt: ComparableTimeMark?): TitleNote {
    val age by produceState(answeredAt?.wholeMinutes(), answeredAt) {
        while (answeredAt != null) {
            value = answeredAt.wholeMinutes()
            delay(TICK)
        }
        value = null
    }
    val shown = age?.takeIf { it >= OLD }
    return TitleNote(shown = shown != null) {
        val said = stringResource(Res.string.answers_from, spokenAgo(shown ?: OLD))
        Box {
            AgeLine(stringResource(Res.string.answers_from, ageAgo(LONGEST)), Modifier.alpha(0f).clearAndSetSemantics {})
            if (shown != null) {
                AgeLine(stringResource(Res.string.answers_from, ageAgo(shown)), Modifier.testTag(ANSWERS_AGE_TAG).spokenAs(said))
            }
        }
    }
}

@Composable
private fun AgeLine(text: String, modifier: Modifier) {
    Text(text, modifier, color = PoctosTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
}

/** In whole minutes, so the screen is drawn again when the words change and not with every look at the clock. */
private fun ComparableTimeMark.wholeMinutes(): Duration = elapsedNow().inWholeMinutes.minutes

/** Twice what "Every 30 s" waits: a screen that asks by itself, and gets its answers, never shows an age. */
private val OLD = 1.minutes

/** A timer sleeps with the device, so the age is right again this long after it woke. */
private val TICK = 5.seconds

/** "364 days ago" is as wide as an age gets. */
private val LONGEST = 364.days
