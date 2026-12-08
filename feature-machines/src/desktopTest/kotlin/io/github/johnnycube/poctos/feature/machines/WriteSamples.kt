package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.ImageNote
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.navigation.Route
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

/** The write states of the screenshot tests: the Actions, the three sheets and the progress after a write. */
object WriteSamples {
    private val everything = MachineActionKind.entries.toSet()
    private val mark = TestTimeSource().markNow()

    val workerState = MachineSamples.troubledWorker
    val worker: Route.Machine = workerState.route
    private val workerTarget = WriteTarget(worker.node, worker.hostname, worker.controlPlane)
    private val controlPlane = MachineSamples.controlPlane.route
    private val controlPlaneTarget = WriteTarget(controlPlane.node, controlPlane.hostname, controlPlane.controlPlane)

    val closed = MachineWritesState(worker, access = WriteAccess(listOf("os:admin"), everything, windowLeft = null))
    val open = closed.copy(access = closed.access!!.copy(windowLeft = 9.minutes + 12.seconds))
    val operator = MachineWritesState(
        worker,
        access = WriteAccess(listOf("os:operator"), setOf(MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN), windowLeft = 4.minutes),
    )
    val reader = MachineWritesState(worker, access = WriteAccess(listOf("os:reader"), emptySet(), windowLeft = null))
    val promptFailed = closed.copy(windowNotice = WindowRequest.Failed(TalosFailure.VaultKeyInvalidated))

    private val unknownReboot = LastWrite("attempt-1", Instant.parse("2026-12-08T14:02:00Z"), MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT")
    val lastUnknown = open.copy(lastWrite = unknownReboot)
    val lastAccepted = open.copy(lastWrite = unknownReboot.copy(outcome = ActionOutcome.ACCEPTED, detail = null))

    private fun ready(
        kind: MachineActionKind,
        target: WriteTarget = workerTarget,
        etcd: EtcdRisk? = null,
        previousUnknown: LastWrite? = null,
    ) = WritePlan.Ready(
        clusterName = DemoTalos.homelab.name,
        roles = listOf("os:admin"),
        target = target,
        action = kind,
        friction = if (kind == MachineActionKind.REBOOT) WriteFriction.Hold else WriteFriction.TypedHostname(target.hostname),
        etcd = etcd,
        currentVersion = if (kind == MachineActionKind.UPGRADE) Outcome.Success(Fixtures.version()) else null,
        previousUnknown = previousUnknown,
    )

    val reboot = open.copy(sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT)))
    val shutdown = open.copy(sheet = WriteSheet(MachineActionKind.SHUTDOWN, ready(MachineActionKind.SHUTDOWN)))
    val upgrade = open.copy(
        sheet = WriteSheet(
            MachineActionKind.UPGRADE,
            ready(MachineActionKind.UPGRADE),
            image = "ghcr.io/siderolabs/installer:v1.16.0",
            imageNotes = listOf(ImageNote.SkipsMinor("v1.14.7", "v1.16.0")),
        ),
    )
    val upgradeEmpty = open.copy(sheet = WriteSheet(MachineActionKind.UPGRADE, ready(MachineActionKind.UPGRADE)))
    val controlPlaneReboot = MachineWritesState(
        controlPlane,
        access = open.access,
        sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT, controlPlaneTarget, EtcdRisk.Remaining(3, 2, quorumLost = false))),
    )
    val controlPlaneQuorum = controlPlaneReboot.copy(
        sheet = WriteSheet(MachineActionKind.SHUTDOWN, ready(MachineActionKind.SHUTDOWN, controlPlaneTarget, EtcdRisk.Remaining(2, 1, quorumLost = true))),
    )
    /** Review M1: the address now answers as another machine. */
    val otherMachine = open.copy(
        sheet = WriteSheet(MachineActionKind.SHUTDOWN, WritePlan.OtherMachine(worker.node, worker.hostname, "talos-cp-1")),
    )
    val unverified = open.copy(sheet = WriteSheet(MachineActionKind.REBOOT, WritePlan.Unverified(TalosFailure.Timeout)))

    /** A hostname with a Cyrillic "о": shown as it is, with the warning to compare it letter by letter. */
    val unusualHostname = open.copy(
        sheet = WriteSheet(
            MachineActionKind.SHUTDOWN,
            ready(MachineActionKind.SHUTDOWN, workerTarget.copy(hostname = "talos-w\u043erker-1")),
        ),
    )

    /** Review L3: a long Image Factory reference from a mirror, shown whole above the button. */
    val upgradeMirror = open.copy(
        sheet = WriteSheet(
            MachineActionKind.UPGRADE,
            ready(MachineActionKind.UPGRADE),
            image = "registry.lan:5000/factory/metal-installer/376567988ad370138ad8b2698212367b8edcb69b5fd68c80be1f2ec7d603b4ba:v1.15.0",
            imageNotes = listOf(ImageNote.OtherRegistry("registry.lan:5000/factory/metal-installer/376567988ad370138ad8b2698212367b8edcb69b5fd68c80be1f2ec7d603b4ba")),
        ),
    )
    val afterUnknown = lastUnknown.copy(
        sheet = WriteSheet(MachineActionKind.REBOOT, ready(MachineActionKind.REBOOT, previousUnknown = unknownReboot)),
    )

    private fun following(kind: MachineActionKind, step: FollowStep, stage: MachineStage? = null, failure: TalosFailure? = null) = FollowState(
        action = kind,
        startedAt = mark,
        step = step,
        seenLeaving = step != FollowStep.WAITING,
        status = stage?.let { MachineStatus(it, ready = it == MachineStage.RUNNING, unmetConditions = emptyList()) },
        failure = failure,
    )

    private val accepted = WriteResult.Accepted("actor-1", "")
    private val away = TalosFailure.Unreachable("connection refused")

    val sending = open.copy(progress = WriteProgress(MachineActionKind.REBOOT))
    val leaving = open.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = accepted, follow = following(MachineActionKind.REBOOT, FollowStep.LEAVING, MachineStage.REBOOTING)))
    val outOfReach = open.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = accepted, follow = following(MachineActionKind.REBOOT, FollowStep.OUT_OF_REACH, failure = away)))
    val back = open.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = accepted, follow = following(MachineActionKind.REBOOT, FollowStep.BACK, MachineStage.RUNNING)))
    val off = open.copy(progress = WriteProgress(MachineActionKind.SHUTDOWN, result = accepted, follow = following(MachineActionKind.SHUTDOWN, FollowStep.OFF, failure = away)))
    val maybeOff = open.copy(
        progress = WriteProgress(
            MachineActionKind.SHUTDOWN,
            result = accepted,
            follow = following(MachineActionKind.SHUTDOWN, FollowStep.MAYBE_OFF, failure = TalosFailure.Unauthenticated).copy(late = true),
        ),
    )
    val noRestartSeen = open.copy(
        progress = WriteProgress(
            MachineActionKind.REBOOT,
            result = accepted,
            follow = following(MachineActionKind.REBOOT, FollowStep.WAITING, MachineStage.RUNNING).copy(late = true),
        ),
    )
    val upgraded = open.copy(
        progress = WriteProgress(
            MachineActionKind.UPGRADE,
            image = "ghcr.io/siderolabs/installer:v1.15.0",
            result = WriteResult.Accepted("actor-1", "Upgrade request received"),
            follow = following(MachineActionKind.UPGRADE, FollowStep.BACK, MachineStage.RUNNING).copy(version = Outcome.Success(Fixtures.version("v1.15.0"))),
        ),
    )
    val upgradeMismatch = upgraded.copy(
        progress = upgraded.progress!!.copy(follow = upgraded.progress.follow!!.copy(version = Outcome.Success(Fixtures.version("v1.14.7")))),
    )
    val refused = open.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.Refused(TalosFailure.PermissionDenied("not authorized"))))
    val unknown = open.copy(
        lastWrite = unknownReboot,
        progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.Unknown("TIMEOUT"), follow = following(MachineActionKind.REBOOT, FollowStep.OUT_OF_REACH, failure = away)),
    )
    val notSent = closed.copy(progress = WriteProgress(MachineActionKind.REBOOT, result = WriteResult.NotSent(NotSentReason.WINDOW_CLOSED)))
}
