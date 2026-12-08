package io.github.johnnycube.poctos.domain.usecase.write

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ClusterId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ObserveWriteWindowsTest {
    @Test
    fun theCountdownTicksEverySecondAndEnds() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        ObserveWriteWindows(kit.window)().test {
            assertEquals(emptyMap(), awaitItem())
            kit.openWindow()
            assertEquals(mapOf(kit.cluster.id to 10.minutes), awaitItem())
            assertEquals(mapOf(kit.cluster.id to 10.minutes - 1.seconds), awaitItem())
            testScheduler.advanceTimeBy(10.minutes - 2.seconds)
            testScheduler.runCurrent()
            assertEquals(mapOf(kit.cluster.id to 1.seconds), expectMostRecentItem())
            testScheduler.advanceTimeBy(1.seconds)
            testScheduler.runCurrent()
            assertEquals(emptyMap<ClusterId, Duration>(), awaitItem())
        }
    }
}
