package io.github.johnnycube.poctos.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.age_days
import io.github.johnnycube.poctos.ui.resources.age_hours
import io.github.johnnycube.poctos.ui.resources.age_minutes
import io.github.johnnycube.poctos.ui.resources.age_now
import io.github.johnnycube.poctos.ui.resources.age_years
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Ages in the kubectl style (`45s`, `12m`, `3h`, `14d`, `2y`), so they read like the server's own Age column. */
fun formatAge(from: Instant, now: Instant): String = formatAge(now - from)

/** A negative age (a clock that is behind the server) shows as `0s` rather than a minus sign that reads as an error. */
fun formatAge(age: Duration): String {
    val seconds = age.inWholeSeconds.coerceAtLeast(0)
    return when {
        seconds < MINUTE -> "${seconds}s"
        seconds < HOUR -> "${seconds / MINUTE}m"
        seconds < DAY -> "${seconds / HOUR}h"
        seconds < YEAR -> "${seconds / DAY}d"
        else -> "${seconds / YEAR}y"
    }
}

/** [age] in words for a sentence, "3 min ago", with the steps of [formatAge]; under a minute "just now". */
@Composable
fun ageAgo(age: Duration): String {
    val seconds = age.inWholeSeconds
    return when {
        seconds < MINUTE -> stringResource(Res.string.age_now)
        seconds < HOUR -> stringResource(Res.string.age_minutes, seconds / MINUTE)
        seconds < DAY -> (seconds / HOUR).toInt().let { pluralStringResource(Res.plurals.age_hours, it, it) }
        seconds < YEAR -> (seconds / DAY).toInt().let { pluralStringResource(Res.plurals.age_days, it, it) }
        else -> (seconds / YEAR).toInt().let { pluralStringResource(Res.plurals.age_years, it, it) }
    }
}

/**
 * The age of a moment on the wall clock, kept up to date, for [ageAgo] and what a screen reader says of it. Null when the
 * phone's clock is more than a minute behind [from]: it was set back, and "just now" would be untrue of a write from yesterday.
 */
@Composable
fun ageOf(from: Instant): Duration? {
    val clock = LocalClock.current
    val now by produceState(clock.now(), clock) { ageTicker(clock).collect { value = it } }
    return (now - from).takeIf { it.inWholeSeconds > -MINUTE }
}

/** The wall clock ages are counted on. A picture of a screen has a fixed one. */
val LocalClock = staticCompositionLocalOf<Clock> { Clock.System }

/**
 * Wall time for "since" and "last seen" labels. Ages change only text, never data, so screens combine this flow with
 * their state instead of rebuilding rows on a timer. Tests pass a fixed flow instead.
 */
fun ageTicker(clock: Clock, period: Duration = 15.seconds): Flow<Instant> = flow {
    while (true) {
        emit(clock.now())
        delay(period)
    }
}

private const val MINUTE = 60L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val YEAR = 365 * DAY
