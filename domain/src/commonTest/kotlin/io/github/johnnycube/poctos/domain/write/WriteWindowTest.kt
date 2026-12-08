package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.testing.TestTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class WriteWindowTest {
    private val time = TestTime()
    private val window = WriteWindow(time)
    private val lab = ClusterId("lab")
    private val edge = ClusterId("edge")
    private val reboot = MachineWrite("10.0.0.1", MachineAction.Reboot)

    private fun open(cluster: ClusterId = lab) = assertNotNull(window.open(cluster, window.lockEpoch))

    @Test
    fun aWindowLastsTenMinutesOnTheMonotonicClock() {
        open()
        assertEquals(10.minutes, window.remaining(lab))
        time.jumpWallClock(Instant.parse("2030-01-01T00:00:00Z"))
        time.advanceBy(9.minutes + 59.seconds)
        assertTrue(window.isOpen(lab))
        time.advanceBy(1.seconds)
        assertFalse(window.isOpen(lab))
        assertTrue(lab !in window.windows.value, "a window that ran out is dropped when read")
    }

    @Test
    fun windowsArePerCluster() {
        open(lab)
        assertFalse(window.isOpen(edge))
        window.close(lab)
        assertFalse(window.isOpen(lab))
    }

    @Test
    fun aWindowDoesNotOpenAfterTheEpochMoved() {
        val epoch = window.lockEpoch
        window.closeAll()
        assertNull(window.open(lab, epoch))
        assertFalse(window.isOpen(lab))
    }

    @Test
    fun closeAllClosesEveryWindow() {
        open(lab)
        open(edge)
        window.closeAll()
        assertTrue(window.windows.value.isEmpty())
    }

    @Test
    fun noTicketWithoutAWindow() {
        assertNull(window.ticket(lab, reboot))
    }

    @Test
    fun aTicketIsClaimedOnce() {
        open()
        val ticket = assertNotNull(window.ticket(lab, reboot))
        assertNull(ticket.refusal())
        assertEquals(reboot, ticket.claim())
        assertNull(ticket.claim())
        assertEquals(TicketRefusal.USED, ticket.refusal())
    }

    @Test
    fun aTicketIsVoidAfterALockOrTheBackground() {
        open()
        val ticket = assertNotNull(window.ticket(lab, reboot))
        window.closeAll()
        open()
        assertEquals(TicketRefusal.LOCKED, ticket.refusal())
        assertNull(ticket.claim())
    }

    @Test
    fun aTicketIsVoidOnceItsWindowClosedEvenWithANewOneOpen() {
        open()
        val ticket = assertNotNull(window.ticket(lab, reboot))
        window.close(lab)
        open()
        assertEquals(TicketRefusal.WINDOW_CLOSED, ticket.refusal())
        assertNull(ticket.claim())
    }

    @Test
    fun aTicketRunsOutAfterFifteenSeconds() {
        open()
        val ticket = assertNotNull(window.ticket(lab, reboot))
        time.advanceBy(15.seconds)
        assertEquals(TicketRefusal.EXPIRED, ticket.refusal())
        assertNull(ticket.claim())
    }

    @Test
    fun aTicketIsVoidWhenItsWindowRanOut() {
        open()
        time.advanceBy(10.minutes - 1.seconds)
        val ticket = assertNotNull(window.ticket(lab, reboot))
        time.advanceBy(1.seconds)
        assertNull(ticket.claim())
    }
}
