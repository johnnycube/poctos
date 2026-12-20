package io.github.johnnycube.poctos.domain.model

import kotlin.time.Instant

// The machine model of the domain. It mirrors what the Talos API answers (talos-kmp's models) without depending on the
// library: only the gateway module `data-talos` knows it, and it maps every answer into these types.

/** Role of a machine in the cluster. */
enum class MachineType {
    UNKNOWN,

    /** The control plane node that bootstrapped the cluster. Runs etcd like every control plane node. */
    INIT,
    CONTROL_PLANE,
    WORKER,
    ;

    val isControlPlane: Boolean get() = this == INIT || this == CONTROL_PLANE
}

/** A node of the cluster from discovery (`talosctl get members`). Every text comes from the cluster. */
data class ClusterMember(
    val id: String,
    val hostname: String,
    val machineType: MachineType,
    /** As text, IPv4 dotted or IPv6 colon notation. */
    val addresses: List<String>,
    /** For example `Talos (v1.14.7)`. */
    val operatingSystem: String,
) {
    /**
     * What the `node` metadata names when poctos asks this machine: its first address that can be named ([NodeName]), else its
     * hostname. The hostname may be one that cannot be named either: every call then fails with [TalosFailure.UnaskableNode].
     */
    val node: String get() = addresses.firstOrNull(NodeName::isAskable) ?: hostname
}

/** A node's own answer to who it is: `talosctl get hostnamestatus` and `talosctl get machinetype`. */
data class NodeIdentity(val hostname: String, val machineType: MachineType)

/** The Talos release a node runs. */
data class TalosVersion(val tag: String, val sha: String, val os: String, val arch: String, val platform: String)

enum class MachineStage { UNKNOWN, BOOTING, INSTALLING, MAINTENANCE, RUNNING, REBOOTING, SHUTTING_DOWN, RESETTING, UPGRADING }

data class UnmetCondition(val name: String, val reason: String)

/** The `MachineStatus` resource. */
data class MachineStatus(val stage: MachineStage, val ready: Boolean, val unmetConditions: List<UnmetCondition>)

enum class ServiceHealth { HEALTHY, UNHEALTHY, UNKNOWN }

/** One system service of a node (`talosctl services`). */
data class ServiceStatus(
    val id: String,
    /** The state machine state, for example `Running`, `Finished`, `Waiting`, `Failed`. */
    val state: String,
    val health: ServiceHealth,
    val healthMessage: String,
    val lastHealthChange: Instant?,
)

/** Memory of a node in bytes. */
data class MemoryUsage(val totalBytes: Long, val availableBytes: Long, val freeBytes: Long) {
    /** Share in use, 0.0 to 1.0; 0.0 when the total is unknown. */
    val usedFraction: Double
        get() = if (totalBytes <= 0) 0.0 else (totalBytes - availableBytes).coerceAtLeast(0).toDouble() / totalBytes

    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0)
}

data class LoadAverage(val load1: Double, val load5: Double, val load15: Double)

/** A member of the etcd cluster, as a control plane node lists it. */
data class EtcdMember(
    val id: ULong,
    val hostname: String,
    val isLearner: Boolean,
    val peerUrls: List<String>,
    val clientUrls: List<String>,
) {
    /** The hosts of [peerUrls] and [clientUrls], lower case, without brackets: Talos puts the node's IP there. */
    val urlHosts: Set<String> get() = (peerUrls + clientUrls).mapNotNull(::urlHost).toSet()

    companion object {
        /**
         * The member of [members] that is the machine at [addresses] (discovery's, and the one poctos dialled) named
         * [hostname] (spec, "Which etcd member a machine is"). Talos names a member by the machine's short hostname, which
         * discovery shows as the full name, and a running etcd keeps its old name after a rename until it restarts; its
         * peer and client URLs carry the machine's IP. So the URLs decide: the one member whose URLs carry one of
         * [addresses]. Only when none does is the name a fallback: the one member named like [hostname] up to its
         * first dot. Null when no member, or more than one, fits: then the machine's member is not known for certain.
         */
        fun of(members: List<EtcdMember>, addresses: Collection<String>, hostname: String): EtcdMember? {
            val wanted = addresses.map(::normalHost).filter { it.isNotEmpty() }.toSet()
            val byUrl = members.filter { member -> member.urlHosts.any { it in wanted } }
            if (byUrl.isNotEmpty()) return byUrl.singleOrNull()
            val short = shortName(hostname)
            if (short.isEmpty()) return null
            return members.filter { shortName(it.hostname) == short }.singleOrNull()
        }

        /** `https://10.5.0.2:2380` gives `10.5.0.2`, `https://[fd00::2]:2380` gives `fd00::2`. */
        fun urlHost(url: String): String? {
            val authority = url.substringAfter("://").substringBefore('/').substringAfterLast('@')
            val host = when {
                authority.startsWith("[") -> authority.substringAfter('[').substringBefore(']')
                authority.count { it == ':' } == 1 -> authority.substringBefore(':')
                else -> authority
            }
            return normalHost(host).ifEmpty { null }
        }

        private fun normalHost(host: String): String = host.trim().removePrefix("[").removeSuffix("]").lowercase()

        private fun shortName(hostname: String): String = hostname.trim().substringBefore('.').lowercase()
    }
}

/** The etcd status of one control plane node. */
data class EtcdMemberStatus(
    val memberId: ULong,
    val leaderId: ULong,
    val dbSizeBytes: Long,
    val dbSizeInUseBytes: Long,
    val raftIndex: Long,
    val raftTerm: Long,
    val isLearner: Boolean,
    val errors: List<String>,
) {
    val isLeader: Boolean get() = memberId != 0UL && memberId == leaderId

    /**
     * No leader at the moment (leader id 0), a voting member, and no error but the one etcd adds for that: an ordinary
     * election looks so for a second or two. A member with an alarm of its own is not merely without a leader.
     */
    val hasNoLeader: Boolean get() = leaderId == 0UL && !isLearner && errors.all { it == NO_LEADER_ERROR }

    /** The errors other than [NO_LEADER_ERROR]: alarms and the like, each a reason of its own. */
    val otherErrors: List<String> get() = errors.filter { it != NO_LEADER_ERROR }

    companion object {
        /**
         * What etcd's Status adds to a member's errors whenever it has no leader (etcd 3.6, `v3rpc/maintenance.go`),
         * passed through by Talos: the missing leader again, not an alarm.
         */
        const val NO_LEADER_ERROR: String = "etcdserver: no leader"
    }
}

/**
 * Everything the machine screen shows about one node. Each part is its own call with its own [Outcome]: one call that
 * fails (an `os:reader` certificate and a call it may not make, a service API that times out) never hides the others,
 * and nothing is folded into an empty value.
 */
data class MachineDetail(
    val version: Outcome<TalosVersion>,
    val status: Outcome<MachineStatus>,
    val services: Outcome<List<ServiceStatus>>,
    val memory: Outcome<MemoryUsage>,
    val load: Outcome<LoadAverage>,
    /** Null for workers: etcd runs on control plane nodes only, so nothing is asked. */
    val etcd: EtcdDetail?,
)

data class EtcdDetail(val members: Outcome<List<EtcdMember>>, val status: Outcome<EtcdMemberStatus>)
