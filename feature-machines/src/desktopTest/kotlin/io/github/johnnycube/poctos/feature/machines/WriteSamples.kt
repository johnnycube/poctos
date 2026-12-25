package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.HeldMachine
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteHold
import io.github.johnnycube.poctos.navigation.Route
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

/** The write states of the screenshot tests: the Actions, the two sheets and the progress after a write. */
object WriteSamples {
    private val everything = MachineActionKind.entries.toSet()
    private val mark = TestTimeSource().markNow()

    val workerState = MachineSamples.troubledWorker
    val worker: Route.Machine = workerState.route
    private val workerTarget = WriteTarget(worker.node, worker.hostname, worker.controlPlane)
    private val controlPlane = MachineSamples.controlPlane.route
    private val controlPlaneTarget = WriteTarget(controlPlane.node, controlPlane.hostname, controlPlane.controlPlane)

    val closed = MachineWritesState(worker, access = WriteAccess(DemoTalos.homelab.name, listOf("os:admin"), everything, windowLeft = null))

    /** Nothing can be sent to this machine, whatever the role. */
    val unaskable = closed.copy(route = MachineSamples.unaskable.route)
    val open = closed.copy(access = closed.access!!.copy(windowLeft = 9.minutes + 12.seconds))
    val reader =
        MachineWritesState(worker, access = WriteAccess(DemoTalos.homelab.name, listOf("os:reader"), emptySet(), windowLeft = null))
    val promptFailed = closed.copy(windowNotice = WindowRequest.Failed(TalosFailure.VaultKeyInvalidated))

    private val unknownReboot =
        LastWrite("attempt-1", Instant.parse("2026-12-08T14:02:00Z"), MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT")

    /** Three minutes after [unknownReboot]. */
    val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-12-08T14:05:00Z")
    }
    val lastUnknown = open.copy(lastWrite = unknownReboot)
    val lastAccepted = open.copy(lastWrite = unknownReboot.copy(outcome = ActionOutcome.ACCEPTED, detail = null))

    private fun ready(
        kind: MachineActionKind,
        target: WriteTarget = workerTarget,
        etcd: EtcdRisk.Remaining? = null,
        previousUnknown: LastWrite? = null,
    ) = WritePlan.Ready(
        cluster = worker.cluster,
        clusterName = DemoTalos.homelab.name,
        roles = listOf("os:admin"),
        target = target,
        action = kind,
        friction = WriteFriction.TypedHostname(target.hostname),
        etcd = etcd,
        previousUnknown = previousUnknown,
    )

    val reboot = open.copy(sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT)))

    /** The same sheet and progress for a machine of the demo cluster. */
    private val demoWorker = Route.Machine(ClusterId.DEMO, "192.0.2.21", "demo-worker-1", controlPlane = false)
    private fun demoSheet(kind: MachineActionKind) = open.copy(
        route = demoWorker,
        access = open.access!!.copy(cluster = "demo", roles = listOf("os:operator")),
        sheet = WriteSheet(
            kind,
            ready(kind, WriteTarget(demoWorker.node, demoWorker.hostname, controlPlane = false))
                .copy(cluster = ClusterId.DEMO, clusterName = "demo", roles = listOf("os:operator")),
        ),
    )
    val demoReboot = demoSheet(MachineActionKind.REBOOT)
    val demoShutdown = demoSheet(MachineActionKind.SHUTDOWN)

    /** [reboot] with its name typed. */
    val rebootTyped = reboot.copy(
        sheet = reboot.sheet!!.copy(typed = TypedText().also { it.type((reboot.sheet.plan as WritePlan.Ready).shown, worker.hostname) }),
    )
    val shutdown = open.copy(sheet = WriteSheet(MachineActionKind.SHUTDOWN, ready(MachineActionKind.SHUTDOWN)))
    val controlPlaneReboot = MachineWritesState(
        controlPlane,
        access = open.access,
        sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT, controlPlaneTarget, EtcdRisk.Remaining(3, 2))),
    )

    /** One of three members is down already, so a second one may not go. */
    val controlPlaneQuorum = controlPlaneReboot.copy(
        sheet = WriteSheet(MachineActionKind.SHUTDOWN, WritePlan.Refused(EtcdRisk.Remaining(voting = 3, remaining = 1))),
    )
    val onlyControlPlane = controlPlaneReboot.copy(
        sheet = WriteSheet(MachineActionKind.REBOOT, WritePlan.Refused(EtcdRisk.OnlyControlPlane)),
    )

    /** A member went down between the sheet and the send. */
    val etcdNotSent = controlPlaneReboot.copy(
        sheet = null,
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.ETCD_QUORUM)),
    )

    /** The address now answers as another machine. */
    val otherMachine = open.copy(
        sheet = WriteSheet(MachineActionKind.SHUTDOWN, WritePlan.OtherMachine(worker.node, worker.hostname, "talos-cp-1")),
    )
    val unverified = open.copy(sheet = WriteSheet(MachineActionKind.REBOOT, WritePlan.Unverified(TalosFailure.Timeout)))

    /**
     * A hostname with a minus sign for its first dash: shown as it is, with the warning to compare it letter by letter.
     * Not a Cyrillic "о" as in the domain's tests: Atkinson Hyperlegible Next has no Cyrillic, so the letter would come
     * from a font of the machine, and the line holding it would be as high as that font makes it, one pixel more or less
     * from one machine to the next. The minus sign is in the bundled fonts, so the picture is the same everywhere.
     */
    val unusualHostname = open.copy(
        sheet = WriteSheet(
            MachineActionKind.SHUTDOWN,
            ready(MachineActionKind.SHUTDOWN, workerTarget.copy(hostname = "talos\u2212worker-1")),
        ),
    )

    val afterUnknown = lastUnknown.copy(
        sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT, previousUnknown = unknownReboot)),
    )

    private fun following(
        kind: MachineActionKind,
        step: FollowStep,
        stage: MachineStage? = null,
        failure: TalosFailure? = null,
    ) = FollowState(
        action = kind,
        startedAt = mark,
        step = step,
        seenLeaving = step != FollowStep.WAITING,
        status = stage?.let { MachineStatus(it, ready = it == MachineStage.RUNNING, unmetConditions = emptyList()) },
        failure = failure,
        attempt = "attempt-1",
    )

    private val accepted = WriteResult.Accepted("actor-1")
    private val away = TalosFailure.Unreachable("connection refused")

    val sending = open.copy(progress = WriteProgress(MachineActionKind.REBOOT))
    val leaving = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.LEAVING, MachineStage.REBOOTING),
        ),
    )
    val demoLeaving = demoReboot.copy(sheet = null, progress = leaving.progress)
    val outOfReach = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.OUT_OF_REACH, failure = away),
        ),
    )
    val settling = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.SETTLING, MachineStage.RUNNING),
        ),
    )
    val back = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.BACK, MachineStage.RUNNING),
        ),
    )
    val off = open.copy(
        progress = WriteProgress(
            MachineActionKind.SHUTDOWN,
            result = accepted,
            follow = following(MachineActionKind.SHUTDOWN, FollowStep.OFF, failure = away),
        ),
    )
    val demoOff = demoShutdown.copy(sheet = null, progress = off.progress)
    val maybeOff = open.copy(
        progress = WriteProgress(
            MachineActionKind.SHUTDOWN,
            result = accepted,
            follow = following(MachineActionKind.SHUTDOWN, FollowStep.MAYBE_OFF, failure = TalosFailure.Unauthenticated).copy(late = true),
        ),
    )
    val unconfirmed = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.UNCONFIRMED, MachineStage.RUNNING).copy(late = true),
        ),
    )
    val noRestartSeen = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.WAITING, MachineStage.RUNNING).copy(late = true),
        ),
    )

    /** The view of the write was closed: it goes on, or it ended meanwhile. */
    private fun hidden(state: MachineWritesState) = state.copy(progress = state.progress!!.copy(hidden = true))
    private fun hold(sentAgo: Int, accepted: Boolean = true) = WriteHold(
        attempt = "attempt-1",
        action = MachineActionKind.REBOOT,
        machine = HeldMachine(worker.node, worker.hostname),
        accepted = accepted,
        since = mark,
        seenLeaving = false,
        sentAgo = sentAgo.minutes,
        left = (10 - sentAgo).minutes,
    )
    val sendingHidden = hidden(sending).copy(hold = hold(0, accepted = false))
    val leavingHidden = hidden(leaving).copy(hold = hold(3))

    /** Another screen's write, or one from before the app was closed: without an answer yet, and accepted a moment ago. */
    val sentElsewhere = open.copy(hold = hold(0, accepted = false))
    val acceptedElsewhere = hidden(leaving).copy(hold = hold(0))

    /** This screen's last write is back, its view closed; another screen's has no answer yet. */
    val sentElsewhereAfterOwn = hidden(back).copy(hold = hold(0, accepted = false).copy(attempt = "attempt-2"))
    val earlierNotSent = open.copy(
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.EARLIER_WRITE)),
        hold = hold(3),
    )
    val backHidden = hidden(back)
    val lateHidden = hidden(noRestartSeen)
    val refused = open.copy(
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.Refused(TalosFailure.PermissionDenied("not authorized"))),
    )
    val unknown = open.copy(
        lastWrite = unknownReboot,
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = WriteResult.Unknown("TIMEOUT"),
            follow = following(MachineActionKind.REBOOT, FollowStep.OUT_OF_REACH, failure = away),
        ),
    )
    val notSent = closed.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.WINDOW_CLOSED)))
    val serverChanged = open.copy(
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.SERVER_CHANGED)),
    )

    /** The confirmation lapsed after the channel took the ticket, before the write went out. */
    val lapsed = open.copy(
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.LAPSED)),
    )

    /** The channel refused the ticket: a mismatch, or one that was used or for another cluster. */
    val ticketRefused = open.copy(
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)),
    )
}
