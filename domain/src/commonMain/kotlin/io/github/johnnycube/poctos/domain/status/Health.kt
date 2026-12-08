package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.ServiceStatus

/**
 * The six states of the status language, shared with pock8s. Lists, details and Home all use this one vocabulary. Each
 * state has its own glyph shape, so it never depends on colour.
 */
enum class HealthState {
    HEALTHY,
    PROGRESSING,
    WARNING,
    FAILED,
    SUSPENDED,
    UNKNOWN,
    ;

    /** Higher values need attention first. Used to sort and to roll several states up into one. */
    val severity: Int
        get() = when (this) {
            FAILED -> 5
            WARNING -> 4
            PROGRESSING -> 3
            UNKNOWN -> 2
            SUSPENDED -> 1
            HEALTHY -> 0
        }

    companion object {
        /** The state to show for a group: the one that needs the most attention. */
        fun worstOf(states: Iterable<HealthState>): HealthState = states.maxByOrNull { it.severity } ?: UNKNOWN
    }
}

/** A state and, when the cluster said why, the reason as the cluster said it (untrusted text). */
data class HealthVerdict(val state: HealthState, val reason: String? = null)

/**
 * How Talos states map to the six states. Kept in one place so the member list, the machine screen and the tests
 * agree.
 */
object TalosHealth {
    /**
     * Running and ready is healthy; running with unmet conditions is a warning that names the first one; boot, install,
     * upgrade, reboot, shutdown and reset are progress; maintenance mode (no configuration applied) is suspended.
     */
    fun of(status: MachineStatus): HealthVerdict = when (status.stage) {
        MachineStage.RUNNING -> if (status.ready && status.unmetConditions.isEmpty()) {
            HealthVerdict(HealthState.HEALTHY)
        } else {
            HealthVerdict(HealthState.WARNING, status.unmetConditions.firstOrNull()?.let { "${it.name}: ${it.reason}" })
        }
        MachineStage.BOOTING, MachineStage.INSTALLING, MachineStage.UPGRADING, MachineStage.REBOOTING,
        MachineStage.SHUTTING_DOWN, MachineStage.RESETTING,
        -> HealthVerdict(HealthState.PROGRESSING, status.stage.label())
        MachineStage.MAINTENANCE -> HealthVerdict(HealthState.SUSPENDED, status.stage.label())
        MachineStage.UNKNOWN -> HealthVerdict(HealthState.UNKNOWN)
    }

    /**
     * A failing health check or a `Failed` state is a failure; a passing check is healthy; a service without a check is
     * judged by its state: `Running` is healthy, `Finished` (a one-shot service that did its job) is suspended, and the
     * start-up states are progress. Anything else is unknown, shown with its state as the reason.
     */
    fun of(service: ServiceStatus): HealthVerdict {
        val state = service.state.trim()
        return when {
            state.equals("Failed", ignoreCase = true) ->
                HealthVerdict(HealthState.FAILED, service.healthMessage.ifBlank { state })
            service.health == ServiceHealth.UNHEALTHY -> HealthVerdict(HealthState.FAILED, service.healthMessage.ifBlank { state })
            service.health == ServiceHealth.HEALTHY -> HealthVerdict(HealthState.HEALTHY, state)
            state.equals("Running", ignoreCase = true) -> HealthVerdict(HealthState.HEALTHY, state)
            state.equals("Finished", ignoreCase = true) -> HealthVerdict(HealthState.SUSPENDED, state)
            STARTING.any { state.equals(it, ignoreCase = true) } -> HealthVerdict(HealthState.PROGRESSING, state)
            else -> HealthVerdict(HealthState.UNKNOWN, state.ifBlank { null })
        }
    }

    /**
     * Alarms are a warning; a learner is still catching up; a member with no leader at the moment is unknown, as during
     * an ordinary election, which ends within a second or two; else healthy. etcd reports a missing leader as an error
     * too ([EtcdMemberStatus.NO_LEADER_ERROR]): that one is the missing leader, not an alarm.
     */
    fun of(etcd: EtcdMemberStatus): HealthVerdict = when {
        etcd.otherErrors.isNotEmpty() -> HealthVerdict(HealthState.WARNING, etcd.otherErrors.first())
        etcd.isLearner -> HealthVerdict(HealthState.PROGRESSING)
        // Leader 0: no leader at the moment, during an election or cut off from the others. Writes wait until one is.
        etcd.leaderId == 0UL -> HealthVerdict(HealthState.UNKNOWN)
        else -> HealthVerdict(HealthState.HEALTHY)
    }

    /**
     * A link that is up is healthy. Down, its lower layer down or not present is a warning, told by glyph and word, only
     * where it means something is cut off: a physical port ([NetworkLink.isPhysical]), or a link that carries an
     * address ([addressed]). Any other link that is down is suspended: every Talos node has tunnel links such as
     * `tunl0` and `sit0` that stay down, and a warning on each would teach to ignore warnings. Dormant is suspended,
     * testing is progress. Unknown is what the kernel says of a loopback and of most virtual links, which work.
     */
    fun of(link: NetworkLink, addressed: Boolean): HealthState = when (link.state) {
        LinkState.UP -> HealthState.HEALTHY
        LinkState.DOWN, LinkState.LOWER_LAYER_DOWN, LinkState.NOT_PRESENT ->
            if (link.isPhysical || addressed) HealthState.WARNING else HealthState.SUSPENDED
        LinkState.DORMANT -> HealthState.SUSPENDED
        LinkState.TESTING -> HealthState.PROGRESSING
        LinkState.UNKNOWN -> HealthState.UNKNOWN
    }

    /** Services in the order an admin wants them: what needs attention first, then by name. */
    fun sorted(services: List<ServiceStatus>): List<ServiceStatus> =
        services.sortedWith(compareByDescending<ServiceStatus> { of(it).state.severity }.thenBy { it.id })

    private val STARTING = listOf("Waiting", "Preparing", "Pre", "Starting", "Initialized", "Stopping", "Skipped")

    private fun MachineStage.label(): String = name.lowercase().split('_').joinToString(" ").replaceFirstChar { it.uppercase() }
}
