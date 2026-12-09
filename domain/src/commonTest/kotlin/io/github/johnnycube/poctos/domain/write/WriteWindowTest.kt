package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class WriteWindowTest {
    private val time = TestTime()
    private val clusters = FakeClusterRepository(listOf(Fixtures.cluster(id = "lab", roles = Fixtures.roles(TalosRole.ADMIN))))
    private val authority = TestWriteAuthority(time, clusters = clusters)
    private val window = authority.window
    private val lab = ClusterId("lab")
    private val edge = ClusterId("edge")
    private val target = WriteTarget("10.0.0.1", "talos-worker-1", controlPlane = false)
    private val reboot = MachineWrite("10.0.0.1", MachineAction.Reboot)

    /** What a write channel of [window] does: a ticket another window issued is refused unspent, its own is taken once. */
    private fun WriteTicket.sentBy(window: WriteWindow): MachineWrite? = if (issuedBy(window)) takeSend() else null

    private fun open(cluster: ClusterId = lab) = assertNotNull(window.open(cluster, window.lockEpoch))

    private suspend fun WriteWindow.mint(
        cluster: ClusterId = lab,
        action: MachineAction = MachineAction.Reboot,
        confirmation: Confirmation = Confirmation.Held(),
    ): Minted = ticket(cluster, target, action, confirmation)

    private suspend fun issued(): WriteTicket = assertIs<Minted.Issued>(window.mint()).ticket

    private fun Minted.reason(): NotSentReason = assertIs<Minted.Denied>(this).reason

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
    fun noTicketWithoutAWindow() = runTest {
        assertEquals(NotSentReason.NO_WINDOW, window.mint().reason())
    }

    @Test
    fun aTicketIsClaimedOnce() = runTest {
        open()
        val ticket = issued()
        assertNull(ticket.refusal())
        assertEquals(reboot, ticket.sentBy(window))
        assertNull(ticket.sentBy(window))
        assertEquals(TicketRefusal.USED, ticket.refusal())
    }

    @Test
    fun aTicketIsVoidAfterALockOrTheBackground() = runTest {
        open()
        val ticket = issued()
        window.closeAll()
        open()
        assertEquals(TicketRefusal.LOCKED, ticket.refusal())
        assertNull(ticket.sentBy(window))
    }

    @Test
    fun aTicketIsVoidOnceItsWindowClosedEvenWithANewOneOpen() = runTest {
        open()
        val ticket = issued()
        window.close(lab)
        open()
        assertEquals(TicketRefusal.WINDOW_CLOSED, ticket.refusal())
        assertNull(ticket.sentBy(window))
    }

    @Test
    fun aTicketRunsOutAfterFifteenSeconds() = runTest {
        open()
        val ticket = issued()
        time.advanceBy(15.seconds)
        assertEquals(TicketRefusal.EXPIRED, ticket.refusal())
        assertNull(ticket.sentBy(window))
    }

    @Test
    fun aTicketIsVoidWhenItsWindowRanOut() = runTest {
        open()
        time.advanceBy(10.minutes - 1.seconds)
        val ticket = issued()
        time.advanceBy(1.seconds)
        assertNull(ticket.sentBy(window))
    }

    @Test
    fun theWindowChecksTheRoleFromItsOwnRepository() = runTest {
        open()
        clusters.save(Fixtures.cluster(id = "lab", roles = Fixtures.roles(TalosRole.READER)))
        assertEquals(NotSentReason.NOT_ALLOWED, window.mint().reason())
        assertEquals(NotSentReason.SESSION, window.mint(cluster = edge).reason(), "a cluster the window does not know")
    }

    @Test
    fun theWindowChecksTheFrictionItselfAndSpendsTheConfirmation() = runTest {
        open()
        assertEquals(NotSentReason.NOT_CONFIRMED, window.mint(action = MachineAction.Shutdown).reason(), "held is too weak for a shutdown")
        val typed = Confirmation.Typed("talos-worker-1")
        assertIs<Minted.Issued>(window.mint(action = MachineAction.Shutdown, confirmation = typed))
        assertEquals(NotSentReason.NOT_CONFIRMED, window.mint(action = MachineAction.Shutdown, confirmation = typed).reason(), "spent")
    }

    @Test
    fun aTicketIsIssuedByItsWindowAlone() = runTest {
        open()
        val ticket = issued()
        assertTrue(ticket.issuedBy(window))
        assertFalse(ticket.issuedBy(TestWriteAuthority(time, clusters = clusters).window))
    }

    @Test
    fun aTicketOfASecondAuthorityIsRefused() = runTest {
        val second = TestWriteAuthority(time, clusters = clusters)
        assertNotNull(second.window.open(lab, second.window.lockEpoch))
        val ticket = assertIs<Minted.Issued>(second.window.mint()).ticket
        assertNull(ticket.sentBy(window), "a gateway of this window does not send another window's ticket")
        // Not spent by the refusal: what a second authority does with its own ticket is no business of ours.
        assertEquals(reboot, ticket.sentBy(second.window))
    }

    @Test
    fun aForgedShapedTicketIsRefused() = runTest {
        open()
        val forger = TestWriteAuthority(time, clusters = clusters)
        assertNotNull(forger.window.open(lab, forger.window.lockEpoch))
        assertNull(forger.ticket(lab, reboot).sentBy(window), "no role, no confirmation, another window: refused")
        assertEquals(reboot, forger.ticket(lab, reboot).sentBy(forger.window), "the same shape, claimed by its own window")
    }

    /** The write channel's way in (M4-5 step A2): the write once, and the ticket asked again without taking it. */
    @Test
    fun takeSendHandsOutTheWriteOnceAndStillAllowedFollowsTheWindow() = runTest {
        open()
        val ticket = issued()
        assertFalse(ticket.stillAllowed(), "nothing handed out yet")
        assertEquals(reboot, ticket.takeSend())
        assertTrue(ticket.stillAllowed())
        assertNull(ticket.takeSend())
        assertNull(ticket.sentBy(window))
        window.close(lab)
        assertFalse(ticket.stillAllowed(), "the window closed")

        open()
        val late = issued()
        assertEquals(reboot, late.takeSend())
        time.advanceBy(WriteWindow.TICKET_LIFETIME)
        assertFalse(late.stillAllowed(), "expired")

        open()
        val locked = issued()
        window.closeAll()
        assertNull(locked.takeSend())
    }

    /** The ticket carries the cluster's endpoints and CA as the window read them from its own repository (Q13). */
    @Test
    fun aTicketCarriesTheClusterTheWindowRead() = runTest {
        open()
        val ticket = issued()
        val stored = Fixtures.cluster(id = "lab", roles = Fixtures.roles(TalosRole.ADMIN))
        assertTrue(ticket.server.admits(stored.endpoints, stored.caFingerprint))
        assertTrue(ticket.server.admits(stored.endpoints.take(1), stored.caFingerprint), "a client of fewer of its endpoints")
        assertFalse(ticket.server.admits(listOf("10.9.9.9"), stored.caFingerprint))
        assertFalse(ticket.server.admits(stored.endpoints, io.github.johnnycube.poctos.domain.model.CaFingerprint("00".repeat(32))))
        // A forged ticket for a cluster its window does not know goes nowhere.
        assertFalse(TestWriteAuthority(time).ticket(edge, reboot).server.admits(stored.endpoints, stored.caFingerprint))
    }
}
