package io.github.johnnycube.poctos.ui.time

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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
