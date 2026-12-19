package io.github.johnnycube.poctos.domain.usecase.write

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.TalosRole
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes

class ObserveWriteAccessTest {
    @Test
    fun anOperatorMayRebootAndShutDown() = runTest {
        val kit = WriteKit(TalosRole.OPERATOR, testScheduler.timeSource)
        ObserveWriteAccess(kit.clusters, kit.window)(kit.cluster.id).test {
            // Named one by one: another action must not be allowed unseen.
            val both = setOf(MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN)
            assertEquals(WriteAccess(kit.cluster.name, listOf("os:operator"), both, null), awaitItem())
            kit.openWindow()
            assertEquals(10.minutes, awaitItem()?.windowLeft)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aReaderMayWriteNothing() = runTest {
        val kit = WriteKit(TalosRole.READER, testScheduler.timeSource)
        ObserveWriteAccess(kit.clusters, kit.window)(kit.cluster.id).test {
            assertEquals(false, awaitItem()?.any)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anImpersonatorMayWriteNothing() = runTest {
        val kit = WriteKit(TalosRole.IMPERSONATOR, testScheduler.timeSource)
        ObserveWriteAccess(kit.clusters, kit.window)(kit.cluster.id).test {
            assertEquals(emptySet(), awaitItem()?.allowed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anAdminMayDoAllThree() = runTest {
        val kit = WriteKit(TalosRole.ADMIN, testScheduler.timeSource)
        ObserveWriteAccess(kit.clusters, kit.window)(kit.cluster.id).test {
            assertEquals(MachineActionKind.entries.toSet(), awaitItem()?.allowed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aRemovedClusterHasNoAccess() = runTest {
        val kit = WriteKit(timeSource = testScheduler.timeSource)
        ObserveWriteAccess(kit.clusters, kit.window)(ClusterId("gone")).test {
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
