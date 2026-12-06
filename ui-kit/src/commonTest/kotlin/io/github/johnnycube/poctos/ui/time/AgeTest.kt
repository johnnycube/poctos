package io.github.johnnycube.poctos.ui.time

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class AgeTest {
    @Test
    fun agesReadLikeKubectl() {
        assertEquals("0s", formatAge(0.seconds))
        assertEquals("59s", formatAge(59.seconds))
        assertEquals("1m", formatAge(60.seconds))
        assertEquals("59m", formatAge(59.minutes + 59.seconds))
        assertEquals("3h", formatAge(3.hours + 59.minutes))
        assertEquals("14d", formatAge(14.days))
        assertEquals("2y", formatAge(800.days))
    }

    @Test
    fun aClockBehindTheServerShowsZeroNotANegativeAge() {
        val now = Instant.parse("2026-12-05T10:00:00Z")
        assertEquals("0s", formatAge(from = now + 5.seconds, now = now))
        assertEquals("5m", formatAge(from = now - 5.minutes, now = now))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theTickerEmitsTheClockEveryPeriod() = runTest {
        var now = Instant.parse("2026-12-05T10:00:00Z")
        val clock = object : Clock {
            override fun now(): Instant = now.also { now += 15.seconds }
        }

        val ticks = ageTicker(clock, 15.seconds).take(3).toList()

        assertEquals(listOf(0, 15, 30).map { Instant.parse("2026-12-05T10:00:00Z") + it.seconds }, ticks)
    }
}
