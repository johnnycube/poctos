package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.Minted
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SendMachineWriteTest {
    private val kit = WriteKit()
    private val writes get() = kit.session.writes

    /** Sessions that run [onOpen] before each open: a lock or a window that closes while the session opens. */
    private class HookedSessions(private val inner: FakeClusterSessions, var onOpen: suspend () -> Unit = {}) : ClusterSessions by inner {
        override suspend fun open(id: ClusterId): Outcome<ClusterSession> {
            onOpen()
            return inner.open(id)
        }
    }

    private val sessions = HookedSessions(kit.sessions)
    private val send = kit.send(sessions = sessions)

    private suspend fun reboot(confirmation: Confirmation? = null, target: WriteTarget = WriteKit.worker) =
        send(kit.cluster.id, target, MachineAction.Reboot, confirmation ?: toReboot(target = target))

    private fun toReboot(acknowledged: String? = null, target: WriteTarget = WriteKit.worker) =
        typed(kit.cluster.id, target, MachineAction.Reboot, acknowledgedUnknown = acknowledged)

    private fun outcomes(): List<Pair<String, ActionOutcome>> = kit.log.all.map { it.attempt to it.outcome }

    @Test
    fun aConfirmedRebootSendsOneWriteBetweenItsTwoRows() = runTest {
        kit.openWindow()
        val result = reboot()
        assertEquals(WriteResult.Accepted("actor-1"), result)
        assertEquals(listOf(MachineWrite(WriteKit.worker.node, MachineAction.Reboot)), writes.sent)
        assertEquals(listOf("attempt-1" to ActionOutcome.STARTED, "attempt-1" to ActionOutcome.ACCEPTED), outcomes())
        val started = kit.log.all.first()
        assertEquals(
            ActionLogEntry(
                at = Instant.parse("2026-12-05T10:00:00Z"),
                attempt = "attempt-1",
                cluster = kit.cluster.id,
                clusterName = "homelab",
                roles = listOf("os:admin"),
                node = "10.20.0.21",
                hostname = "talos-worker-1",
                action = MachineActionKind.REBOOT,
                outcome = ActionOutcome.STARTED,
                detail = null,
                ca = kit.cluster.caFingerprint,
            ),
            started,
        )
        assertEquals("actor-1", kit.log.all.last().detail)
    }

    /** A confirmation is for the write its sheet showed, in every part: anything else sends nothing and leaves no row. */
    @Test
    fun aConfirmationOfAnotherWriteSendsNothing() = runTest {
        kit.openWindow()
        val worker = WriteKit.worker
        val twin = worker.copy(node = "10.20.0.22")
        val others = mapOf(
            "the other action" to typed(kit.cluster.id, worker, MachineAction.Shutdown),
            "another node of the same name" to typed(kit.cluster.id, twin, MachineAction.Reboot),
            "the name typed on another machine's sheet" to
                typed(kit.cluster.id, WriteKit.controlPlane, MachineAction.Reboot, text = worker.hostname),
            "another registration" to typed(ClusterId("lab-again"), worker, MachineAction.Reboot),
            "another type of machine" to typed(kit.cluster.id, worker.copy(controlPlane = true), MachineAction.Reboot),
        )
        for ((what, confirmation) in others) {
            assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot(confirmation), what)
        }
        assertTrue(writes.sent.isEmpty())
        assertTrue(kit.log.all.isEmpty())
        assertEquals(WriteResult.Accepted("actor-1"), reboot())
    }

    @Test
    fun oneConfirmationSendsOneWrite() = runTest {
        kit.openWindow()
        val confirmation = toReboot()
        reboot(confirmation)
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot(confirmation))
        assertEquals(1, writes.sent.size)
        assertEquals(2, kit.log.all.size)
    }

    @Test
    fun theFrictionMustBeAnsweredExactly() = runTest {
        kit.openWindow()
        val notConfirmed = WriteResult.NotSent(NotSentReason.NOT_CONFIRMED)
        // A reboot asks the same as a shutdown, and nothing else answers it.
        for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
            for (text in listOf("Talos-worker-1", "talos-worker-1 ", "talos-worker-2", "")) {
                assertEquals(
                    notConfirmed,
                    send(kit.cluster.id, WriteKit.worker, action, typed(kit.cluster.id, WriteKit.worker, action, text)),
                    "${action.kind}: $text",
                )
            }
        }
        assertTrue(writes.sent.isEmpty())
        assertTrue(kit.log.all.isEmpty(), "what was not confirmed is no action")
    }

    /**
     * A read-only registration of the same server next to the admin one changes nothing for a write through the
     * admin one: every registration asks the action's friction today, so the strictest is the same (`WriteDecisionsTest`).
     */
    @Test
    fun aSecondRegistrationOfTheServerAsksTheSameFriction() = runTest {
        kit.clusters.save(
            kit.cluster.copy(id = ClusterId("lab-reader"), identity = kit.cluster.identity.copy(roles = Fixtures.roles(TalosRole.READER))),
        )
        kit.openWindow()
        val notConfirmed = WriteResult.NotSent(NotSentReason.NOT_CONFIRMED)
        val other = typed(kit.cluster.id, WriteKit.worker, MachineAction.Shutdown, "talos-worker-2")
        assertEquals(notConfirmed, send(kit.cluster.id, WriteKit.worker, MachineAction.Shutdown, other))
        assertTrue(reboot() is WriteResult.Accepted)
        assertEquals(1, writes.sent.size)
    }

    @Test
    fun theRoleIsCheckedAgainstTheStoredCluster() = runTest {
        val reader = WriteKit(TalosRole.READER)
        reader.openWindow()
        val result = reader.send()(
            reader.cluster.id,
            WriteKit.worker,
            MachineAction.Shutdown,
            typed(reader.cluster.id, WriteKit.worker, MachineAction.Shutdown),
        )
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), result)
        assertTrue(reader.session.writes.sent.isEmpty())
    }

    /**
     * A second copy of the use case, on the app's one window but with a repository of its own that makes a reader
     * certificate an admin, gets no ticket: the window reads the role from its own repository.
     * The friction is the window's own reading too: a confirmation weaker than the action's is refused there,
     * whatever the use case checked.
     */
    @Test
    fun aUseCaseWithARepositoryOfItsOwnCannotLowerTheRoleOrTheFriction() = runTest {
        val reader = WriteKit(TalosRole.READER)
        reader.openWindow()
        val lowered = FakeClusterRepository(listOf(reader.cluster.copy(identity = kit.cluster.identity)))
        val rogue = reader.send(clusters = lowered)
        val shutdown = rogue(
            reader.cluster.id,
            WriteKit.worker,
            MachineAction.Shutdown,
            typed(reader.cluster.id, WriteKit.worker, MachineAction.Shutdown),
        )
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), shutdown)
        assertTrue(reader.session.writes.sent.isEmpty())

        kit.openWindow()
        val typed = toReboot()
        assertEquals(Minted.Denied::class, kit.window.ticket(kit.cluster.id, WriteKit.controlPlane, MachineAction.Reboot, typed)::class)
        assertEquals(WriteResult.Accepted("actor-1"), reboot(typed), "the refusal did not spend the confirmation")
    }

    /** The window ran out, or closed at the background, while the sheet was open: the log has the confirmed attempt. */
    @Test
    fun withoutAWindowNothingIsSentAndTheLogSaysSo() = runTest {
        assertEquals(WriteResult.NotSent(NotSentReason.NO_WINDOW), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf(ActionOutcome.NOT_SENT to "NO_WINDOW"), kit.log.all.map { it.outcome to it.detail })
        kit.openWindow()
        assertEquals(WriteResult.Accepted("actor-1"), reboot(), "it holds nothing and asks for nothing")
    }

    /** A screen that went away as the window refused: the row is written all the same. */
    @Test
    fun aCancelWhileTheRefusalOfAClosedWindowIsLoggedKeepsTheRow() = runTest {
        kit.log.onAppend = { delay(1.seconds) }
        val call = async { reboot() }
        runCurrent()
        call.cancel()
        advanceTimeBy(2.seconds)
        assertEquals(listOf(ActionOutcome.NOT_SENT to "NO_WINDOW"), kit.log.all.map { it.outcome to it.detail })
    }

    @Test
    fun aLockWhileTheSessionOpensVoidsTheConfirmation() = runTest {
        kit.openWindow()
        sessions.onOpen = { kit.window.closeAll() }
        assertEquals(WriteResult.NotSent(NotSentReason.LOCKED), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf("attempt-1" to ActionOutcome.NOT_SENT), outcomes())
        assertEquals("LOCKED", kit.log.all.single().detail)
    }

    /** A confirmation that ran out while the session opened lapsed: the user is told so, not that it was refused. */
    @Test
    fun aConfirmationThatRunsOutWhileTheSessionOpensLapsed() = runTest {
        kit.openWindow()
        sessions.onOpen = { kit.time.advanceBy(WriteWindow.TICKET_LIFETIME) }
        assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals("EXPIRED", kit.log.all.single().detail)
    }

    @Test
    fun aWindowClosedAndOpenedAgainVoidsTheConfirmation() = runTest {
        kit.openWindow()
        sessions.onOpen = {
            kit.window.close(kit.cluster.id)
            kit.openWindow()
        }
        assertEquals(WriteResult.NotSent(NotSentReason.WINDOW_CLOSED), reboot())
        assertTrue(writes.sent.isEmpty())
    }

    /** Confirmed and on its way when the cluster is removed: before the ticket was used nothing leaves. */
    @Test
    fun aClusterRemovedWhileTheSessionOpensVoidsTheConfirmation() = runTest {
        kit.openWindow()
        sessions.onOpen = { RemoveCluster(kit.clusters, FakeCredentialVault(), kit.sessions, kit.window)(kit.cluster.id) }
        assertEquals(WriteResult.NotSent(NotSentReason.WINDOW_CLOSED), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals("WINDOW_CLOSED", kit.log.all.single().detail)
    }

    @Test
    fun aLockWhileTheStartedRowIsWrittenStopsTheSend() = runTest {
        kit.openWindow()
        kit.log.onAppend = { if (it.outcome == ActionOutcome.STARTED) kit.window.closeAll() }
        assertEquals(WriteResult.NotSent(NotSentReason.TICKET_REFUSED), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf("attempt-1" to ActionOutcome.STARTED, "attempt-1" to ActionOutcome.NOT_SENT), outcomes())
    }

    @Test
    fun aSessionThatDoesNotOpenSendsNothing() = runTest {
        kit.openWindow()
        kit.sessions.failures[kit.cluster.id] = TalosFailure.VaultLocked
        assertEquals(WriteResult.NotSent(NotSentReason.SESSION, TalosFailure.VaultLocked), reboot())
        assertEquals("SESSION_VAULT_LOCKED", kit.log.all.single().detail)
    }

    private fun nodeSays(identity: NodeIdentity) {
        kit.session.machines[WriteKit.worker.node] = kit.session.machines.getValue(WriteKit.worker.node).copy(identity = identity)
    }

    /**
     * The plan asked the node minutes ago; by the send its address may belong to another machine. The node
     * is asked again right before the ticket is claimed, and the write goes nowhere else.
     */
    @Test
    fun aNodeThatIsAnotherMachineByTheSendGetsNothing() = runTest {
        kit.openWindow()
        nodeSays(NodeIdentity("talos-cp-1", MachineType.CONTROL_PLANE))
        assertEquals(WriteResult.NotSent(NotSentReason.OTHER_MACHINE), reboot())
        nodeSays(NodeIdentity("talos-worker-1", MachineType.CONTROL_PLANE))
        assertEquals(WriteResult.NotSent(NotSentReason.OTHER_MACHINE), reboot(), "the same name with another type")
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf(ActionOutcome.NOT_SENT to "OTHER_MACHINE"), kit.log.all.map { it.outcome to it.detail }.distinct())
        assertEquals(2, kit.log.all.size)
        assertEquals(WriteKit.worker.node, kit.session.calls.last { it.first == TalosCall.IDENTITY }.second)
        nodeSays(NodeIdentity("talos-worker-1", MachineType.WORKER))
        assertEquals(WriteResult.Accepted("actor-1"), reboot())
    }

    /** A node that cannot say what it is right before the send gets nothing, and nothing left. */
    @Test
    fun aNodeThatCannotSayWhatItIsByTheSendGetsNothing() = runTest {
        kit.openWindow()
        kit.session.failures[TalosCall.IDENTITY] = TalosFailure.Timeout
        assertEquals(WriteResult.NotSent(NotSentReason.UNVERIFIED, TalosFailure.Timeout), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf(ActionOutcome.NOT_SENT to "UNVERIFIED_TIMEOUT"), kit.log.all.map { it.outcome to it.detail })
    }

    /**
     * The plan judged etcd minutes ago; by the send a second control plane node may be down. Judged again right
     * before the ticket is claimed, a write that would leave etcd without its quorum is not sent.
     */
    @Test
    fun aControlPlaneNodeIsJudgedAgainRightBeforeTheSend() = runTest {
        kit.openWindow()
        kit.session.machines["10.20.0.13"] = kit.session.machines.getValue("10.20.0.13").copy(
            failures = mapOf(TalosCall.ETCD_STATUS to TalosFailure.Unreachable("no route to host")),
        )
        assertEquals(WriteResult.NotSent(NotSentReason.ETCD_QUORUM), reboot(target = WriteKit.controlPlane))
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf(ActionOutcome.NOT_SENT to "ETCD_QUORUM"), kit.log.all.map { it.outcome to it.detail })
        kit.session.machines["10.20.0.13"] = kit.session.machines.getValue("10.20.0.13").copy(failures = emptyMap())
        assertEquals(WriteResult.Accepted("actor-1"), reboot(target = WriteKit.controlPlane))
    }

    @Test
    fun withoutTheStartedRowNothingIsSent() = runTest {
        kit.openWindow()
        kit.log.failing = true
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), reboot())
        assertTrue(writes.sent.isEmpty())
    }

    /**
     * The log writes the started row, but too late for the send. Nothing left, and the log says so:
     * the next sheet asks about no unknown outcome.
     */
    @Test
    fun aStartedRowThatLandsTooLateIsFollowedByNotSent() = runTest {
        kit.openWindow()
        kit.log.onAppend = { if (it.outcome == ActionOutcome.STARTED) withContext(NonCancellable) { delay(11.seconds) } }
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), reboot())
        assertTrue(writes.sent.isEmpty())
        assertEquals(
            listOf(ActionOutcome.STARTED to null, ActionOutcome.NOT_SENT to "LOG_UNAVAILABLE"),
            kit.log.all.map { it.outcome to it.detail },
        )
        kit.log.onAppend = {}
        assertEquals(WriteResult.Accepted("actor-1"), reboot(), "with no unknown outcome to name")
    }

    /** The log hangs for the started row and for the one after it: the send still ends, with the same answer. */
    @Test
    fun aLogThatTakesNoRowStillEndsTheSend() = runTest {
        kit.openWindow()
        kit.log.onAppend = { awaitCancellation() }
        assertEquals(WriteResult.NotSent(NotSentReason.LOG_UNAVAILABLE), reboot())
        assertEquals(20.seconds.inWholeMilliseconds, testScheduler.currentTime)
        assertTrue(writes.sent.isEmpty())
        assertTrue(kit.log.all.isEmpty())
    }

    @Test
    fun aRefusalIsLoggedWithoutTheServersMessage() = runTest {
        kit.openWindow()
        writes.answer = { WriteResult.Refused(TalosFailure.PermissionDenied("not authorized: secret detail")) }
        assertEquals(WriteResult.Refused(TalosFailure.PermissionDenied("not authorized: secret detail")), reboot())
        assertEquals("PERMISSION_DENIED", kit.log.all.last().detail)
        writes.answer = { WriteResult.Refused(TalosFailure.Server("FAILED_PRECONDITION", "method is not supported in container mode")) }
        reboot()
        assertEquals("SERVER_FAILED_PRECONDITION", kit.log.all.last().detail)
        // The channel's own word, for a write talos-kmp refused to send (a fault of the library).
        writes.answer = { WriteResult.Refused(TalosFailure.Unexpected("talos-kmp refused to send the write"), "LIBRARY_REFUSED") }
        reboot()
        assertEquals(ActionOutcome.REFUSED to "LIBRARY_REFUSED", kit.log.all.last().let { it.outcome to it.detail })
    }

    @Test
    fun anUnknownOutcomeIsLoggedAsSuch() = runTest {
        kit.openWindow()
        writes.answer = { WriteResult.Unknown("UNAVAILABLE") }
        assertEquals(WriteResult.Unknown("UNAVAILABLE"), reboot())
        assertEquals(ActionOutcome.UNKNOWN to "UNAVAILABLE", kit.log.all.last().let { it.outcome to it.detail })
    }

    @Test
    fun afterAnUnknownOutcomeOnlyAConfirmationThatNamesItSends() = runTest {
        kit.openWindow()
        writes.answer = { WriteResult.Unknown("TIMEOUT") }
        reboot()
        writes.answer = { WriteResult.Accepted("actor") }
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot())
        assertEquals(
            WriteResult.NotSent(NotSentReason.NOT_CONFIRMED),
            reboot(toReboot("attempt-0")),
        )
        assertEquals(WriteResult.Accepted("actor"), reboot(toReboot("attempt-1")))
        assertEquals(2, writes.sent.size)
    }

    /** A write that was not sent does not stand in for the unknown one before it. */
    @Test
    fun aWriteThatWasNotSentDoesNotClearAnUnknownOutcome() = runTest {
        kit.openWindow()
        writes.answer = { WriteResult.Unknown("TIMEOUT") }
        reboot()
        kit.sessions.failures[kit.cluster.id] = TalosFailure.VaultLocked
        assertEquals(
            WriteResult.NotSent(NotSentReason.SESSION, TalosFailure.VaultLocked),
            reboot(toReboot("attempt-1")),
        )
        kit.sessions.failures.clear()
        writes.answer = { WriteResult.Accepted("actor") }
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), reboot())
        assertEquals(WriteResult.Accepted("actor"), reboot(toReboot("attempt-1")))
    }

    @Test
    fun aCancelDuringTheSendDoesNotLoseItsOutcome() = runTest {
        kit.openWindow()
        writes.hold = CompletableDeferred()
        val call = async { reboot() }
        runCurrent()
        assertEquals(1, writes.sent.size)
        call.cancel()
        writes.release()
        runCurrent()
        assertEquals(listOf("attempt-1" to ActionOutcome.STARTED, "attempt-1" to ActionOutcome.ACCEPTED), outcomes())
    }

    @Test
    fun aCancelBeforeTheSessionOpenedSendsNothingAndSaysSo() = runTest {
        kit.openWindow()
        val gate = CompletableDeferred<Unit>()
        sessions.onOpen = { gate.await() }
        val call = async { reboot() }
        runCurrent()
        call.cancel()
        runCurrent()
        assertTrue(writes.sent.isEmpty())
        assertEquals(listOf("attempt-1" to ActionOutcome.NOT_SENT), outcomes())
        assertEquals("CANCELLED", kit.log.all.single().detail)
    }

    /**
     * A send that never answers, run beside the test: its result is read only once it completed, and the hold is let
     * go at the end, so a send without its bound fails the test at once instead of hanging it.
     */
    private fun TestScope.neverAnswered(block: suspend () -> WriteResult, check: (Deferred<WriteResult>) -> Unit) {
        writes.hold = CompletableDeferred()
        val call = backgroundScope.async { block() }
        try {
            check(call)
        } finally {
            writes.release()
        }
    }

    @Test
    fun aRebootThatNeverAnswersEndsUnknownAfterAMinute() = runTest {
        kit.openWindow()
        neverAnswered({ reboot() }) { call ->
            advanceTimeBy(59.seconds)
            assertFalse(call.isCompleted)
            advanceTimeBy(2.seconds)
            assertTrue(call.isCompleted, "the send is bounded")
            assertEquals(WriteResult.Unknown(SendMachineWrite.TIMEOUT), call.getCompleted())
        }
        assertEquals(ActionOutcome.UNKNOWN to "TIMEOUT", kit.log.all.last().let { it.outcome to it.detail })
    }

    /** Whatever the sender throws, the started row gets its outcome and nothing escapes. */
    @Test
    fun anExceptionFromTheSenderIsAnUnknownOutcome() = runTest {
        kit.openWindow()
        writes.answer = { throw IllegalStateException("boom after the request left") }
        assertEquals(WriteResult.Unknown(SendMachineWrite.EXCEPTION), reboot())
        assertEquals(
            listOf(ActionOutcome.STARTED to null, ActionOutcome.UNKNOWN to "EXCEPTION"),
            kit.log.all.map {
                it.outcome to it.detail
            },
        )
    }

    @Test
    fun aCancellationFromInsideTheSenderIsAnUnknownOutcome() = runTest {
        kit.openWindow()
        writes.answer = { throw CancellationException("the library's own cancellation") }
        assertEquals(WriteResult.Unknown(SendMachineWrite.SENDER_CANCELLED), reboot())
        assertEquals(
            listOf(ActionOutcome.STARTED to null, ActionOutcome.UNKNOWN to "SENDER_CANCELLED"),
            kit.log.all.map { it.outcome to it.detail },
        )
    }

    /** A machine without a name is confirmed by nothing, not by typing nothing. */
    @Test
    fun aBlankHostnameIsNeverConfirmed() = runTest {
        kit.openWindow()
        val nameless = WriteTarget(WriteKit.worker.node, "", controlPlane = false)
        for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
            assertEquals(
                WriteResult.NotSent(NotSentReason.NOT_CONFIRMED),
                send(kit.cluster.id, nameless, action, typed(kit.cluster.id, nameless, action, "")),
                "${action.kind}",
            )
        }
        assertTrue(writes.sent.isEmpty())
    }

    @Test
    fun aSessionThatClosesEndsTheWaitAsUnknown() = runTest {
        kit.openWindow()
        writes.hold = CompletableDeferred()
        val call = async { reboot() }
        runCurrent()
        kit.sessions.disposeAll()
        runCurrent()
        assertEquals(WriteResult.Unknown(SendMachineWrite.SESSION_CLOSED), call.await())
        assertEquals(ActionOutcome.UNKNOWN to "SESSION_CLOSED", kit.log.all.last().let { it.outcome to it.detail })
    }

    /**
     * A full lock while the write's attempt waits for its TLS handshake: the session closes,
     * talos-kmp ends the client's sockets and says, moments later, that nothing left. That answer is believed, not
     * overtaken by the close: nothing was sent, which the user can act on, where an unknown outcome asks them to check.
     */
    @Test
    fun theSendersAnswerMomentsAfterTheSessionClosedIsBelieved() = runTest {
        kit.openWindow()
        val sender = writes
        sender.hold = CompletableDeferred()
        sender.answer = { WriteResult.NotSent(NotSentReason.SESSION) }
        val call = async { reboot() }
        runCurrent()
        kit.sessions.disposeAll()
        advanceTimeBy(SendMachineWrite.CLOSED_ANSWER_GRACE - 1.seconds)
        sender.release()
        assertEquals(WriteResult.NotSent(NotSentReason.SESSION), call.await())
        assertEquals(ActionOutcome.NOT_SENT to "SESSION", kit.log.all.last().let { it.outcome to it.detail })
    }

    /**
     * Within the grace the sender's answer is taken as it is, never made better: an unknown outcome stays unknown, and
     * an accepted write stays accepted. Only the sender knows what left.
     */
    @Test
    fun anUnknownAnswerWithinTheGraceStaysUnknown() = runTest {
        kit.openWindow()
        val sender = writes
        sender.hold = CompletableDeferred()
        sender.answer = { WriteResult.Unknown(SendMachineWrite.SESSION_CLOSED) }
        val call = async { reboot() }
        runCurrent()
        kit.sessions.disposeAll()
        advanceTimeBy(1.seconds)
        sender.release()
        assertEquals(WriteResult.Unknown(SendMachineWrite.SESSION_CLOSED), call.await())
        assertEquals(ActionOutcome.UNKNOWN to "SESSION_CLOSED", kit.log.all.last().let { it.outcome to it.detail })
    }

    @Test
    fun anAcceptedAnswerWithinTheGraceIsAccepted() = runTest {
        kit.openWindow()
        val sender = writes
        sender.hold = CompletableDeferred()
        sender.answer = { WriteResult.Accepted("actor-1") }
        val call = async { reboot() }
        runCurrent()
        kit.sessions.disposeAll()
        advanceTimeBy(1.seconds)
        sender.release()
        assertEquals(WriteResult.Accepted("actor-1"), call.await())
        assertEquals(ActionOutcome.ACCEPTED to "actor-1", kit.log.all.last().let { it.outcome to it.detail })
    }

    /** An answer later than the grace after the close is not waited for: the outcome stays unknown. */
    @Test
    fun theSendersAnswerLongAfterTheSessionClosedIsNotWaitedFor() = runTest {
        kit.openWindow()
        val sender = writes
        sender.hold = CompletableDeferred()
        sender.answer = { WriteResult.NotSent(NotSentReason.SESSION) }
        val call = async { reboot() }
        runCurrent()
        kit.sessions.disposeAll()
        advanceTimeBy(SendMachineWrite.CLOSED_ANSWER_GRACE + 1.seconds)
        assertTrue(call.isCompleted, "the send waited past the grace")
        sender.release()
        assertEquals(WriteResult.Unknown(SendMachineWrite.SESSION_CLOSED), call.await())
        assertEquals(ActionOutcome.UNKNOWN to "SESSION_CLOSED", kit.log.all.last().let { it.outcome to it.detail })
    }

    /** The log keeps a fixed word per failure, never the server's words; a name missing from a certificate has its own. */
    @Test
    fun aFailureIsLoggedAsAFixedWord() {
        assertEquals(
            "NAME_MISMATCH",
            SendMachineWrite.detailOf(TalosFailure.ServerNameMismatch("lb.lab", listOf("cp-1"), everyEndpoint = true)),
        )
        assertEquals("TLS_VERSION", SendMachineWrite.detailOf(TalosFailure.TlsVersionUnsupported(everyEndpoint = true)))
        assertEquals("PERMISSION_DENIED", SendMachineWrite.detailOf(TalosFailure.PermissionDenied("not authorized")))
    }
}
