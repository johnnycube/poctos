package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NodeIdentity
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.domain.usecase.write.CloseWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteHold
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class MachineWritesViewModelTest {
    private val worker = Route.Machine(DemoTalos.homelab.id, "10.20.0.21", "talos-worker-1", controlPlane = false)
    private val controlPlane = Route.Machine(DemoTalos.homelab.id, "10.20.0.12", "talos-cp-2", controlPlane = true)

    /** [worker] through a second import of its cluster. */
    private val workerAgain = worker.copy(cluster = ClusterId("homelab-again"))
    private val scopes = mutableListOf<CoroutineScope>()

    private inner class Kit(
        val scope: TestScope,
        role: TalosRole = TalosRole.ADMIN,
        ids: IdGenerator = SequentialIds("attempt-"),
    ) {
        private val homelab = DemoTalos.homelab.copy(identity = DemoTalos.homelab.identity.copy(roles = Fixtures.roles(role)))
        val clusters = FakeClusterRepository(listOf(homelab, homelab.copy(id = workerAgain.cluster, name = "homelab again")))
        val sessions = FakeClusterSessions { id, session -> DemoTalos.script(if (id == workerAgain.cluster) homelab.id else id, session) }
        val reauth = FakeReauth()
        val authority = TestWriteAuthority(scope.testScheduler.timeSource, verifier = reauth, clusters = clusters)
        val window = authority.window
        val log = FakeActionLog()
        val time = TestTime()
        val seen = SeenLeaving()
        val session get() = sessions.session(DemoTalos.homelab.id)
        val useCases = useCases(ids)

        /** The use cases of one run of the app: what was held in memory is gone in the next one, the log is not. */
        fun useCases(
            ids: IdGenerator,
            holds: MachineHolds = MachineHolds(log, time, scope.testScheduler.timeSource),
        ) = MachineWritesUseCases(
            ObserveWriteAccess(clusters, window),
            RequestWriteWindow(clusters, window, reauth, authority.openWriteWindow),
            CloseWriteWindow(window),
            ObserveLastWrite(clusters, log),
            ObserveWriteHold(clusters, holds),
            PlanMachineWrite(clusters, sessions, window, log, seen, time),
            authority.sendMachineWrite(clusters, sessions, log, seen, time, ids, holds),
            FollowMachineWrite(sessions, scope.testScheduler.timeSource, seen, time, holds),
            ObserveReloads(sessions),
            WhileUnlocked(sessions),
        )

        fun viewModel(route: Route.Machine = worker, useCases: MachineWritesUseCases = this.useCases): MachineWritesViewModel {
            val vmScope = CoroutineScope(UnconfinedTestDispatcher(scope.testScheduler))
            scopes += vmScope
            return MachineWritesViewModel(route, useCases, vmScope)
        }
    }

    /**
     * The ViewModels' scopes share the test's scheduler, and a write that is followed polls forever: they end with the
     * test body, before `runTest` runs what is left on the scheduler.
     */
    private fun runWrites(block: suspend TestScope.() -> Unit) = runTest {
        try {
            block()
        } finally {
            scopes.forEach { it.cancel() }
        }
    }

    @AfterTest
    fun stop() {
        scopes.forEach { it.cancel() }
    }

    private fun running() = Outcome.Success(Fixtures.runningStatus())

    private fun stage(stage: MachineStage) = Outcome.Success(MachineStatus(stage, ready = false, unmetConditions = emptyList()))

    @Test
    fun theWindowOpensOnlyAfterAFreshAuthentication() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        assertNull(vm.state.value.access?.windowLeft)
        vm.onIntent(WriteIntent.OpenWindow)
        assertEquals(10.minutes, vm.state.value.access?.windowLeft)
        assertEquals(1, kit.reauth.prompts.size)
        vm.onIntent(WriteIntent.CloseWindow)
        assertNull(vm.state.value.access?.windowLeft)
        vm.onIntent(WriteIntent.OpenWindow)
        assertEquals(2, kit.reauth.prompts.size, "each window asks again")
    }

    @Test
    fun aDismissedPromptOrALockDuringItOpensNothingAndSaysNothing() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        kit.reauth.failure = TalosFailure.AuthenticationCancelled
        vm.onIntent(WriteIntent.OpenWindow)
        assertNull(vm.state.value.access?.windowLeft)
        assertNull(vm.state.value.windowNotice)
        kit.reauth.failure = null
        kit.reauth.duringPrompt = { kit.window.closeAll() }
        vm.onIntent(WriteIntent.OpenWindow)
        assertNull(vm.state.value.access?.windowLeft)
        assertFalse(vm.state.value.requestingWindow)
    }

    /** The prompt goes with the lock, not with the user's next tap, and nothing is left to show after the unlock. */
    @Test
    fun aLockClosesThePromptAndSaysNothingAfterTheUnlock() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        var closed = false
        kit.reauth.duringPrompt = {
            try {
                awaitCancellation()
            } finally {
                closed = true
            }
        }
        vm.onIntent(WriteIntent.OpenWindow)
        assertTrue(vm.state.value.requestingWindow)
        LockApp(kit.sessions, FakeCredentialVault(), kit.window)()
        assertTrue(closed, "the prompt is still up behind the lock")
        assertFalse(vm.state.value.requestingWindow)
        assertNull(vm.state.value.windowNotice)

        kit.reauth.duringPrompt = {}
        vm.onIntent(WriteIntent.OpenWindow)
        assertEquals(1, kit.reauth.prompts.size, "no prompt while locked")

        kit.sessions.resume()
        assertNull(vm.state.value.windowNotice)
        assertNull(vm.state.value.access?.windowLeft)
        vm.onIntent(WriteIntent.OpenWindow)
        assertEquals(10.minutes, vm.state.value.access?.windowLeft, "asked again after the unlock, it opens")
    }

    /** The screen goes off under the prompt: Android may end it with an error before the lock is there to cancel it. */
    @Test
    fun aFailureFromJustBeforeTheLockIsNotShownAfterTheUnlock() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        kit.reauth.failure = TalosFailure.Unexpected("the screen went off")
        vm.onIntent(WriteIntent.OpenWindow)
        assertNotNull(vm.state.value.windowNotice)
        LockApp(kit.sessions, FakeCredentialVault(), kit.window)()
        kit.sessions.resume()
        assertNull(vm.state.value.windowNotice)
    }

    @Test
    fun aFailedPromptSaysWhy() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        kit.reauth.failure = TalosFailure.VaultKeyInvalidated
        vm.onIntent(WriteIntent.OpenWindow)
        assertEquals(WindowRequest.Failed(TalosFailure.VaultKeyInvalidated), vm.state.value.windowNotice)
    }

    @Test
    fun theWindowClosesAfterTenMinutes() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(5.minutes, vm.state.value.access?.windowLeft)
        advanceTimeBy(5.minutes)
        runCurrent()
        assertNull(vm.state.value.access?.windowLeft)
    }

    @Test
    fun anOperatorMayRebootAndShutDownAndAReaderGetsNoWindow() = runWrites {
        val operator = Kit(this, TalosRole.OPERATOR).viewModel()
        assertEquals(setOf(MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN), operator.state.value.access?.allowed)
        val readerKit = Kit(this, TalosRole.READER)
        val reader = readerKit.viewModel()
        assertEquals(false, reader.state.value.access?.any)
        reader.onIntent(WriteIntent.OpenWindow)
        assertEquals(WindowRequest.NotAllowed, reader.state.value.windowNotice)
        assertTrue(readerKit.reauth.prompts.isEmpty())
    }

    @Test
    fun aRebootIsSentOnceAndFollowedUntilTheMachineIsBack() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] =
            ArrayDeque(listOf(stage(MachineStage.REBOOTING), Outcome.Failure(TalosFailure.Timeout), running()))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        val plan = assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        assertEquals(WriteFriction.TypedHostname(worker.hostname), plan.friction)
        val confirmation = typed()
        vm.onIntent(WriteIntent.Confirm(confirmation))
        vm.onIntent(WriteIntent.Confirm(confirmation))
        assertNull(vm.state.value.sheet, "the sheet closes into the progress view before the call")
        assertEquals(listOf(MachineWrite(worker.node, MachineAction.Reboot)), kit.session.writes.sent)
        val progress = assertNotNull(vm.state.value.progress)
        assertIs<WriteResult.Accepted>(progress.result)
        assertTrue(vm.state.value.busy)
        advanceTimeBy(10.seconds)
        assertEquals(FollowStep.SETTLING, vm.state.value.progress?.follow?.step)
        assertTrue(vm.state.value.underWay, "ready for a moment is not back")
        advanceTimeBy(FollowMachineWrite.READY_FOR)
        assertEquals(FollowStep.BACK, vm.state.value.progress?.follow?.step)
        assertEquals(ActionOutcome.ACCEPTED, vm.state.value.lastWrite?.outcome)
        vm.onIntent(WriteIntent.DismissProgress)
        assertFalse(vm.state.value.busy)
        assertEquals(1, kit.session.writes.sent.size)
    }

    /** The emulator walk of 0.2.0: a refused reboot was still called under way beside its result. */
    @Test
    fun aRefusedWriteIsNotUnderWayWhileItsResultIsShown() = runWrites {
        val kit = Kit(this)
        kit.session.writes.answer = { WriteResult.Refused(TalosFailure.Timeout) }
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertIs<WriteResult.Refused>(vm.state.value.progress?.result)
        assertNull(vm.state.value.progress?.follow)
        assertTrue(vm.state.value.busy, "the actions stay disabled while the result is shown")
        assertFalse(vm.state.value.underWay)
    }

    @Test
    fun anAcceptedWriteIsUnderWayUntilTheMachineIsBack() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] =
            ArrayDeque(listOf(stage(MachineStage.REBOOTING), Outcome.Failure(TalosFailure.Timeout), running()))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertIs<WriteResult.Accepted>(vm.state.value.progress?.result)
        assertTrue(vm.state.value.underWay)
        advanceTimeBy(10.seconds)
        assertEquals(FollowStep.SETTLING, vm.state.value.progress?.follow?.step)
        assertTrue(vm.state.value.underWay, "ready for a moment is not back")
        advanceTimeBy(FollowMachineWrite.READY_FOR)
        assertEquals(FollowStep.BACK, vm.state.value.progress?.follow?.step)
        assertFalse(vm.state.value.underWay)
        assertTrue(vm.state.value.busy)
    }

    /** What ui-kit's sheet makes of the plan for [route] once its hostname is typed. */
    private fun typed(
        action: MachineActionKind = MachineActionKind.REBOOT,
        route: Route.Machine = worker,
        acknowledgedUnknown: String? = null,
    ) = Confirmation.Typed(
        route.hostname,
        ShownWrite(route.cluster, WriteTarget(route.node, route.hostname, route.controlPlane), action),
        acknowledgedUnknown,
    )

    private fun MachineWritesViewModel.reboot(acknowledgedUnknown: String? = null, route: Route.Machine = worker) {
        onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        onIntent(WriteIntent.Confirm(typed(route = route, acknowledgedUnknown = acknowledgedUnknown)))
    }

    /** Whatever the screen lets through: no sheet opens and nothing more is sent. */
    private fun Kit.assertNoOtherWrite(vm: MachineWritesViewModel, why: String) {
        assertTrue(vm.state.value.busy, why)
        assertTrue(vm.state.value.underWay, why)
        for (kind in MachineActionKind.entries) {
            vm.onIntent(WriteIntent.Start(kind))
            assertNull(vm.state.value.sheet, why)
        }
        vm.onIntent(WriteIntent.Confirm(typed(acknowledgedUnknown = "attempt-1")))
        assertEquals(1, session.writes.sent.size, why)
    }

    /** Esc closed the view of a write without an answer, and a second one could be sent beside it. */
    @Test
    fun closingTheViewOfAWriteWithoutAnAnswerFreesNothing() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING), running()))
        kit.session.writes.hold = CompletableDeferred()
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.reboot()
        vm.onIntent(WriteIntent.DismissProgress)
        assertEquals(true, vm.state.value.progress?.hidden)
        kit.assertNoOtherWrite(vm, "no answer yet")

        vm.onIntent(WriteIntent.ShowProgress)
        assertEquals(false, vm.state.value.progress?.hidden)
        vm.onIntent(WriteIntent.DismissProgress)
        kit.session.writes.release()
        assertIs<WriteResult.Accepted>(vm.state.value.progress?.result)
        assertEquals(true, vm.state.value.progress?.hidden, "its answer opens nothing by itself")
        kit.assertNoOtherWrite(vm, "accepted, and followed behind the closed view")

        advanceTimeBy(10.seconds)
        assertEquals(FollowStep.SETTLING, vm.state.value.progress?.follow?.step)
        assertTrue(vm.state.value.underWay, "ready for a moment is not back")
        advanceTimeBy(FollowMachineWrite.READY_FOR)
        assertEquals(FollowStep.BACK, vm.state.value.progress?.follow?.step, "the follow goes on behind the closed view")
        assertFalse(vm.state.value.busy)
        assertFalse(vm.state.value.underWay)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        assertNull(vm.state.value.progress)
    }

    /** The spec's "under way or followed"; the follow of a machine that never comes back holds the actions 10 minutes. */
    @Test
    fun closingTheViewOfAFollowedWriteFreesTheActionsOnlyAtItsEnd() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING), Outcome.Failure(TalosFailure.Timeout)))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.reboot()
        vm.onIntent(WriteIntent.DismissProgress)
        kit.assertNoOtherWrite(vm, "followed")
        advanceTimeBy(FollowMachineWrite.LATE_AFTER - 10.seconds)
        kit.assertNoOtherWrite(vm, "still followed")
        advanceTimeBy(20.seconds)
        assertFalse(vm.state.value.busy, "a machine that never comes back locks nobody out")
        assertFalse(vm.state.value.underWay)

        val polls = kit.session.calls.size
        advanceTimeBy(5.minutes)
        assertEquals(polls, kit.session.calls.size, "behind a closed view the follow ends with its 10 minutes")
        vm.onIntent(WriteIntent.ShowProgress)
        advanceTimeBy(10.seconds)
        assertTrue(kit.session.calls.size > polls, "opened again it looks again")
        assertTrue(vm.state.value.busy)
        vm.onIntent(WriteIntent.DismissProgress)
        assertNull(vm.state.value.progress)
        assertFalse(vm.state.value.busy)
    }

    /** A lock stops the follow and frees nothing; after the unlock the follow goes on behind the closed view to its end. */
    @Test
    fun aLockDoesNotFreeTheActions() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.reboot()
        vm.onIntent(WriteIntent.DismissProgress)
        LockApp(kit.sessions, FakeCredentialVault(), kit.window)()
        advanceTimeBy(1.minutes)
        assertTrue(vm.state.value.busy)
        // The session after the unlock is a new one, whose machine runs.
        kit.sessions.resume()
        assertTrue(vm.state.value.busy)
        advanceTimeBy(FollowMachineWrite.READY_FOR + 1.seconds)
        assertEquals(FollowStep.BACK, vm.state.value.progress?.follow?.step)
        assertEquals(true, vm.state.value.progress?.hidden)
        assertFalse(vm.state.value.busy)
    }

    /** The lock closed the window, and after the unlock the old sheet still offered its button. */
    @Test
    fun aLockClosesTheSheetAlsoWhileItIsPrepared() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        val lock = LockApp(kit.sessions, FakeCredentialVault(), kit.window)
        for (action in MachineActionKind.entries) {
            vm.onIntent(WriteIntent.OpenWindow)
            vm.onIntent(WriteIntent.Start(action))
            assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
            lock()
            assertNull(vm.state.value.sheet, "$action")
            kit.sessions.resume()
            assertNull(vm.state.value.sheet, "$action, after the unlock")
            vm.onIntent(WriteIntent.Confirm(typed()))
            assertNull(vm.state.value.progress, "nothing is left to confirm")
        }

        kit.session.hold(TalosCall.IDENTITY)
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        assertNull(assertNotNull(vm.state.value.sheet).plan)
        lock()
        assertNull(vm.state.value.sheet)
        assertTrue(kit.session.writes.sent.isEmpty())
    }

    /** The typed name lives with its sheet and in no saved state, so the next sheet starts empty. */
    @Test
    fun theTypedNameLivesAndEndsWithItsSheet() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        fun open(kind: MachineActionKind = MachineActionKind.REBOOT) {
            vm.onIntent(WriteIntent.OpenWindow)
            vm.onIntent(WriteIntent.Start(kind))
            val sheet = assertNotNull(vm.state.value.sheet)
            val shown = assertIs<WritePlan.Ready>(sheet.plan).shown
            assertEquals("", sheet.typed.of(shown))
            sheet.typed.type(shown, "talos-work")
            // What else changes on the screen leaves it.
            vm.onIntent(WriteIntent.DismissNotice)
            assertEquals("talos-work", vm.state.value.sheet?.typed?.of(shown))
        }
        open()
        vm.onIntent(WriteIntent.DismissSheet)
        open()
        // From one sheet to the other too.
        open(MachineActionKind.SHUTDOWN)
        LockApp(kit.sessions, FakeCredentialVault(), kit.window)()
        kit.sessions.resume()
        open()
        vm.onIntent(WriteIntent.DismissSheet)
        assertNull(vm.state.value.sheet)
    }

    /** The end of a sheet that was closed or confirmed is not the end of what came after it. */
    @Test
    fun aLockLeavesTheProgressOfAWriteAndAClosedSheetTakesNothingWithIt() = runWrites {
        val kit = Kit(this)
        kit.session.writes.answer = { WriteResult.Refused(TalosFailure.Timeout) }
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.SHUTDOWN))
        vm.onIntent(WriteIntent.DismissSheet)
        vm.reboot()
        val progress = assertNotNull(vm.state.value.progress)
        LockApp(kit.sessions, FakeCredentialVault(), kit.window)()
        kit.sessions.resume()
        assertEquals(progress, vm.state.value.progress)
    }

    /** The user is there and reading: a window that ends by its time leaves the sheet, and the send says why it sends nothing. */
    @Test
    fun aWindowThatEndsByItsTimeLeavesTheSheetAndSendsNothing() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        advanceTimeBy(10.minutes)
        runCurrent()
        assertNull(vm.state.value.access?.windowLeft)
        assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertEquals(WriteResult.NotSent(NotSentReason.NO_WINDOW), vm.state.value.progress?.result)
        assertTrue(kit.session.writes.sent.isEmpty())
    }

    /** A cancellation that is not this screen's own gives no answer: without one the actions would be off for good. */
    @Test
    fun aSendThatWasCancelledBeforeItBeganIsNotSent() = runWrites {
        val kit = Kit(this, ids = { throw CancellationException("the session closed") })
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.reboot()
        assertEquals(WriteResult.NotSent(NotSentReason.CANCELLED), vm.state.value.progress?.result)
        assertEquals(emptyList(), kit.session.writes.sent)
        vm.onIntent(WriteIntent.DismissProgress)
        assertFalse(vm.state.value.busy)
    }

    /** Refused, not sent or unknown behind a closed view: the result waits to be opened and holds nothing. */
    @Test
    fun aResultBehindAClosedViewHoldsNothing() = runWrites {
        val results =
            listOf(WriteResult.Refused(TalosFailure.Timeout), WriteResult.NotSent(NotSentReason.LAPSED), WriteResult.Unknown("TIMEOUT"))
        for (result in results) {
            val kit = Kit(this)
            kit.session.writes.hold = CompletableDeferred()
            kit.session.writes.answer = { result }
            val vm = kit.viewModel()
            vm.onIntent(WriteIntent.OpenWindow)
            vm.reboot()
            vm.onIntent(WriteIntent.DismissProgress)
            kit.session.writes.release()
            assertEquals(result, vm.state.value.progress?.result)
            assertFalse(vm.state.value.busy, "$result")
            assertFalse(vm.state.value.underWay, "$result")
            vm.onIntent(WriteIntent.ShowProgress)
            assertEquals(result, vm.state.value.progress?.result, "it can still be read")
            vm.onIntent(WriteIntent.DismissProgress)
            assertNull(vm.state.value.progress)
        }
    }

    @Test
    fun theWindowIsCheckedAtSendTime() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        kit.window.closeAll()
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertEquals(WriteResult.NotSent(NotSentReason.NO_WINDOW), vm.state.value.progress?.result)
        assertTrue(kit.session.writes.sent.isEmpty())
        assertNull(vm.state.value.progress?.follow)
    }

    @Test
    fun anUnknownOutcomeHasNoRetryAndTheNextSheetNamesIt() = runWrites {
        val kit = Kit(this)
        kit.session.writes.answer = { WriteResult.Unknown("TIMEOUT") }
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running()))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertEquals(WriteResult.Unknown("TIMEOUT"), vm.state.value.progress?.result)
        assertNotNull(vm.state.value.progress?.follow, "the node is watched anyway")
        assertTrue(vm.state.value.lastWrite?.unknown == true)
        assertEquals(1, kit.session.writes.sent.size, "nothing is sent again by itself")
        advanceTimeBy(1.minutes)
        assertEquals(1, kit.session.writes.sent.size)

        vm.onIntent(WriteIntent.DismissProgress)
        kit.session.writes.answer = { WriteResult.Accepted("actor") }
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        val plan = assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        assertEquals("attempt-1", plan.previousUnknown?.attempt)
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), vm.state.value.progress?.result)
        vm.onIntent(WriteIntent.DismissProgress)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        vm.onIntent(WriteIntent.Confirm(typed(acknowledgedUnknown = "attempt-1")))
        assertIs<WriteResult.Accepted>(vm.state.value.progress?.result)
        assertEquals(2, kit.session.writes.sent.size)
    }

    @Test
    fun aControlPlaneSheetSaysWhatRemainsOfEtcd() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel(controlPlane)
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.SHUTDOWN))
        val plan = assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        assertNotNull(plan.etcd)
    }

    /** The screen's machine is not the node's answer; the sheet says so, and nothing can be confirmed. */
    @Test
    fun aNodeThatIsAnotherMachineGetsNoWrite() = runWrites {
        val kit = Kit(this)
        val machine = kit.session.machines.getValue(worker.node)
        kit.session.machines[worker.node] = machine.copy(identity = NodeIdentity("talos-cp-1", MachineType.CONTROL_PLANE))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        assertEquals(WritePlan.OtherMachine(worker.node, "talos-worker-1", "talos-cp-1"), vm.state.value.sheet?.plan)
        vm.onIntent(WriteIntent.Confirm(typed()))
        assertEquals(emptyList(), kit.session.writes.sent)
        assertNull(vm.state.value.progress)
    }

    /** The write goes to the machine as its node described itself: a control plane node discovery did not name as one. */
    @Test
    fun theWriteGoesToTheMachineTheNodeDescribed() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running()))
        val machine = kit.session.machines.getValue(worker.node)
        // Its own etcd status names its member, so etcd can be judged; a node whose member is not known is refused.
        kit.session.machines[worker.node] = machine.copy(
            identity = NodeIdentity("talos-worker-1", MachineType.CONTROL_PLANE),
            etcdStatus = Fixtures.etcdStatus(0x99uL, 0x1a2b3c00uL),
        )
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        val plan = assertIs<WritePlan.Ready>(vm.state.value.sheet?.plan)
        assertTrue(plan.target.controlPlane)
        assertNotNull(plan.etcd)
        vm.onIntent(WriteIntent.Confirm(typed(route = worker.copy(controlPlane = true))))
        assertEquals(listOf(MachineWrite(worker.node, MachineAction.Reboot)), kit.session.writes.sent)
        assertEquals("talos-worker-1", kit.log.all.first().hostname)
    }

    @Test
    fun noSheetOpensWhileAWriteIsFollowed() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        vm.onIntent(WriteIntent.Confirm(typed()))
        vm.onIntent(WriteIntent.Start(MachineActionKind.REBOOT))
        assertNull(vm.state.value.sheet)
        runCurrent()
    }

    // The hold is the domain's; a write that this screen did not send is shown and followed here too.

    private fun assertFrozen(vm: MachineWritesViewModel, why: String) {
        assertTrue(vm.state.value.busy, why)
        assertTrue(vm.state.value.underWay, why)
        MachineActionKind.entries.forEach { vm.onIntent(WriteIntent.Start(it)) }
        assertNull(vm.state.value.sheet, why)
    }

    @Test
    fun aWriteSentThroughAnotherRegistrationHoldsTheActionsHereToo() = runWrites {
        val kit = Kit(this)
        val there = kit.viewModel()
        val here = kit.viewModel(workerAgain)
        kit.sessions.session(workerAgain.cluster).statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING), running()))
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        kit.session.writes.hold = CompletableDeferred()
        there.onIntent(WriteIntent.OpenWindow)
        here.onIntent(WriteIntent.OpenWindow)
        assertFalse(here.state.value.busy)
        there.reboot()
        assertFrozen(here, "no answer yet")
        assertEquals(false, here.state.value.hold?.accepted)
        assertNull(here.state.value.progress, "there is nothing to follow yet")

        kit.session.writes.release()
        assertFrozen(here, "accepted")
        assertEquals(MachineActionKind.REBOOT, here.state.value.hold?.action)
        assertEquals(true, here.state.value.progress?.hidden, "followed, and no view opens by itself")
        here.onIntent(WriteIntent.ShowProgress)
        assertEquals(FollowStep.LEAVING, here.state.value.progress?.follow?.step)
        here.onIntent(WriteIntent.DismissProgress)
        assertFrozen(here, "its view closed again")

        // This screen sees it back, and that frees the other one, whose own polls still see it leaving.
        there.onIntent(WriteIntent.DismissProgress)
        assertTrue(there.state.value.busy)
        advanceTimeBy(FollowMachineWrite.READY_FOR + 10.seconds)
        assertEquals(FollowStep.BACK, here.state.value.progress?.follow?.step)
        assertFalse(here.state.value.busy)
        assertFalse(there.state.value.busy)
        assertEquals(0, kit.sessions.session(workerAgain.cluster).writes.sent.size)
    }

    @Test
    fun aWriteFromBeforeTheRestartHoldsTheActionsUntilTheMachineIsBack() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        val before = kit.viewModel()
        before.onIntent(WriteIntent.OpenWindow)
        before.reboot()
        scopes.forEach { it.cancel() }

        kit.time.advanceBy(3.minutes)
        val after = kit.viewModel(useCases = kit.useCases(SequentialIds("later-")))
        assertFrozen(after, "accepted before the restart")
        assertEquals(listOf(3.minutes, 7.minutes), after.state.value.hold?.let { listOf(it.sentAgo, it.left) })
        after.onIntent(WriteIntent.ShowProgress)
        assertIs<WriteResult.Accepted>(after.state.value.progress?.result)
        assertEquals(FollowStep.LEAVING, after.state.value.progress?.follow?.step)
        after.onIntent(WriteIntent.DismissProgress)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running()))
        advanceTimeBy(FollowMachineWrite.READY_FOR + 5.seconds)
        assertFalse(after.state.value.busy)
        after.reboot()
        assertEquals(2, kit.session.writes.sent.size)
    }

    /** A machine that was back before poctos looked again: nothing proves it, so the 10 minutes are the end. */
    @Test
    fun aWriteFromBeforeTheRestartEndsWithItsTenMinutes() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(running()))
        val before = kit.viewModel()
        before.onIntent(WriteIntent.OpenWindow)
        before.reboot()
        scopes.forEach { it.cancel() }
        kit.time.advanceBy(3.minutes)
        val after = kit.viewModel(useCases = kit.useCases(SequentialIds("later-")))
        advanceTimeBy(7.minutes - 1.seconds)
        assertFrozen(after, "never seen leaving")
        advanceTimeBy(10.seconds)
        assertFalse(after.state.value.busy)
        assertFalse(after.state.value.underWay)
    }

    /** A second machine of the same name: its actions are held too, but that it runs does not free the one that is restarting. */
    @Test
    fun theScreenOfAMachineOfTheSameNameFreesNothing() = runWrites {
        val kit = Kit(this)
        val twin = worker.copy(node = "10.20.0.77")
        kit.session.machines[twin.node] = kit.session.machines.getValue(worker.node)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        kit.session.statusScript[twin.node] = ArrayDeque(listOf(running()))
        val here = kit.viewModel()
        here.onIntent(WriteIntent.OpenWindow)
        here.reboot()
        val there = kit.viewModel(twin)
        advanceTimeBy(FollowMachineWrite.READY_FOR + 10.seconds)
        assertFrozen(there, "held by its name")
        assertEquals(FollowStep.WAITING, there.state.value.progress?.follow?.step)
        here.onIntent(WriteIntent.DismissProgress)
        assertFrozen(here, "still restarting")
    }

    /** Whatever the screen let through: the domain refuses, the view says so, and then the Actions show the earlier write. */
    @Test
    fun aSheetThatWasOpenWhenAnotherWriteWentOutSendsNothing() = runWrites {
        val kit = Kit(this)
        kit.sessions.session(workerAgain.cluster).statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        val there = kit.viewModel()
        val here = kit.viewModel(workerAgain)
        there.onIntent(WriteIntent.OpenWindow)
        here.onIntent(WriteIntent.OpenWindow)
        here.onIntent(WriteIntent.Start(MachineActionKind.SHUTDOWN))
        assertIs<WritePlan.Ready>(here.state.value.sheet?.plan)
        there.reboot()
        here.onIntent(WriteIntent.Confirm(typed(MachineActionKind.SHUTDOWN, workerAgain)))
        assertEquals(WriteResult.NotSent(NotSentReason.EARLIER_WRITE), here.state.value.progress?.result)
        here.onIntent(WriteIntent.DismissProgress)
        assertFrozen(here, "the earlier write goes on")
        assertEquals(MachineActionKind.REBOOT, here.state.value.progress?.action, "the view is the earlier write's")
        assertIs<WriteResult.Accepted>(here.state.value.progress?.result)
    }

    @Test
    fun theActionsWaitUntilItIsKnownWhetherAWriteHoldsTheMachine() = runWrites {
        val kit = Kit(this)
        val read = CompletableDeferred<Unit>()
        kit.log.onRead = { read.await() }
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        assertTrue(vm.state.value.busy)
        assertFalse(vm.state.value.underWay, "nothing is said to be under way")
        read.complete(Unit)
        assertFalse(vm.state.value.busy)
    }

    /** Decision 8: the write went out, and only then something was cancelled. "Not sent" would invite a second one. */
    @Test
    fun aCancellationAfterTheSendIsNeverCalledNotSent() = runWrites {
        val kit = Kit(this)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        kit.log.onAppend = { if (it.outcome == ActionOutcome.ACCEPTED) throw CancellationException("the database closed") }
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.reboot()
        assertIs<WriteResult.Accepted>(vm.state.value.progress?.result)
        vm.onIntent(WriteIntent.DismissProgress)
        kit.assertNoOtherWrite(vm, "followed")
    }

    /** This screen's own write ended, and its view is open; another screen's write holds the machine. */
    @Test
    fun showProgressOpensTheViewOfTheWriteThatHoldsTheMachine() = runWrites {
        val kit = Kit(this)
        val here = kit.viewModel()
        val there = kit.viewModel(workerAgain)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING), running()))
        kit.sessions.session(workerAgain.cluster).statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        here.onIntent(WriteIntent.OpenWindow)
        there.onIntent(WriteIntent.OpenWindow)
        here.reboot()
        advanceTimeBy(FollowMachineWrite.READY_FOR + 10.seconds)
        assertEquals(FollowStep.BACK, here.state.value.progress?.follow?.step)
        there.onIntent(WriteIntent.DismissProgress)
        there.reboot(route = workerAgain)
        assertIs<WriteResult.Accepted>(there.state.value.progress?.result)
        assertNull(here.state.value.viewable, "the open view is not the one the hold is about")
        here.onIntent(WriteIntent.DismissProgress)
        here.onIntent(WriteIntent.ShowProgress)
        val state = here.state.value
        assertEquals(there.state.value.progress?.follow?.attempt, state.hold?.attempt)
        assertEquals(state.hold?.attempt, state.progress?.follow?.attempt)
        assertEquals(false, state.progress?.hidden)
    }

    /** "Probably off" may be the phone's own lost network: nothing else is sent until it is back or the 10 minutes passed. */
    @Test
    fun aMachineThatReadsOffKeepsTheActionsOffUntilTheTenMinutesPassed() = runWrites {
        val kit = Kit(this)
        val gone = Outcome.Failure(TalosFailure.Unreachable("no route to host"))
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.SHUTTING_DOWN), gone))
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        vm.onIntent(WriteIntent.Start(MachineActionKind.SHUTDOWN))
        vm.onIntent(WriteIntent.Confirm(typed(MachineActionKind.SHUTDOWN)))
        advanceTimeBy(1.minutes)
        assertEquals(FollowStep.OFF, vm.state.value.progress?.follow?.step)
        vm.onIntent(WriteIntent.DismissProgress)
        assertFrozen(vm, "off frees nothing")
        advanceTimeBy(9.minutes + 10.seconds)
        assertFalse(vm.state.value.busy)
        assertFalse(vm.state.value.underWay)
    }

    /** The address belongs to another machine after the write. Once the 10 minutes are over nothing is asked any more. */
    private fun Kit.becomesAnotherMachine() {
        session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING), running()))
        val machine = session.machines.getValue(worker.node)
        session.machines[worker.node] = machine.copy(identity = machine.identity.copy(hostname = "talos-other"))
    }

    private fun Kit.calls() = session.calls.count { it.first == TalosCall.MACHINE_STATUS || it.first == TalosCall.IDENTITY }

    @Test
    fun anOpenViewOfAMachineThatGivesAnotherNameEndsWithTheHold() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        vm.reboot()
        kit.becomesAnotherMachine()
        advanceTimeBy(9.minutes + 50.seconds)
        assertEquals(FollowStep.SETTLING, vm.state.value.progress?.follow?.step)
        advanceTimeBy(20.seconds)
        assertEquals(FollowStep.UNCONFIRMED, vm.state.value.progress?.follow?.step)
        assertFalse(vm.state.value.underWay)
        val asked = kit.calls()
        advanceTimeBy(5.minutes)
        assertEquals(asked, kit.calls())
        // Closed at its end it is over, as after the other ends: nothing to open again, nothing asked, and the actions are free.
        vm.onIntent(WriteIntent.DismissProgress)
        vm.onIntent(WriteIntent.ShowProgress)
        advanceTimeBy(1.minutes)
        assertNull(vm.state.value.progress)
        assertFalse(vm.state.value.busy)
        assertEquals(asked, kit.calls())
    }

    /** Closed before the end, the follow stops there; opened again later it looks for itself, and then says the same. */
    @Test
    fun aViewClosedBeforeTheHoldEndedComesToTheSameEndWhenItIsOpenedAgain() = runWrites {
        val kit = Kit(this)
        val vm = kit.viewModel()
        vm.onIntent(WriteIntent.OpenWindow)
        kit.session.statusScript[worker.node] = ArrayDeque(listOf(stage(MachineStage.REBOOTING)))
        vm.reboot()
        vm.onIntent(WriteIntent.DismissProgress)
        kit.becomesAnotherMachine()
        advanceTimeBy(12.minutes)
        assertFalse(vm.state.value.busy)
        vm.onIntent(WriteIntent.ShowProgress)
        advanceTimeBy(FollowMachineWrite.READY_FOR + 5.seconds)
        assertEquals(FollowStep.UNCONFIRMED, vm.state.value.progress?.follow?.step)
        val asked = kit.calls()
        advanceTimeBy(1.minutes)
        assertEquals(asked, kit.calls())
    }
}
