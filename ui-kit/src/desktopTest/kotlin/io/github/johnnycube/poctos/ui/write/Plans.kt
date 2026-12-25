package io.github.johnnycube.poctos.ui.write

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteFriction
import kotlin.time.Instant

/** The plan of a sheet for one worker, [unknown] being the attempt of an earlier write with an unknown outcome. */
internal fun plan(
    action: MachineActionKind = MachineActionKind.REBOOT,
    hostname: String = "talos-worker-2",
    unknown: String? = null,
) = WritePlan.Ready(
    cluster = ClusterId("lab"),
    clusterName = "homelab",
    roles = listOf("os:admin"),
    target = WriteTarget("10.20.0.22", hostname, controlPlane = false),
    action = action,
    friction = WriteFriction.TypedHostname(hostname),
    etcd = null,
    previousUnknown = unknown?.let {
        LastWrite(it, Instant.parse("2026-12-08T14:02:00Z"), MachineActionKind.REBOOT, ActionOutcome.UNKNOWN, "TIMEOUT")
    },
)

/** The sheet of [plan] with its name typed already. */
internal fun typedFor(plan: WritePlan.Ready) = TypedText().also { it.type(plan.shown, plan.target.hostname) }

/** As long as a hostname gets, in one label of 63 characters. */
internal const val LONGEST_HOSTNAME = "ip-10-20-30-40-compute-eu-central-1-internal-example-pool-a-007"
