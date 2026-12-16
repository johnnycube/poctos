package io.github.johnnycube.poctos.domain.model

/**
 * One Talos cluster, whichever registration named it (spec, "One write at a time"): its CA, which Talos makes per cluster,
 * and every registration imported with that CA. A write of the action log is this cluster's when its row carries the CA; a
 * row from before the log kept the CA is, when one of [registrations] sent it.
 */
data class SameCluster(val ca: CaFingerprint, val registrations: Set<ClusterId>) {
    fun machine(nodes: Collection<String>, hostname: String): SameMachine = SameMachine(this, nodes.toSet(), hostname)

    fun machine(target: WriteTarget): SameMachine = machine(listOf(target.node), target.hostname)

    companion object {
        fun of(cluster: TalosCluster, registrations: List<TalosCluster>): SameCluster = SameCluster(
            cluster.caFingerprint,
            registrations.filter { it.caFingerprint == cluster.caFingerprint }.map(TalosCluster::id).toSet() + cluster.id,
        )
    }
}

/**
 * One machine of [cluster], as a write tells it from the others: a node at one of [nodes], or one that gave [hostname] as its
 * own name. One of the two is enough, the cautious side: discovery can give a machine another address or another name between
 * two writes. Where they disagree (the address with another name, the name at another address), it counts as the same
 * machine. An empty hostname names nothing.
 */
data class SameMachine(val cluster: SameCluster, val nodes: Set<String>, val hostname: String) {
    /** Whether [row] is about this machine. The database's queries say the same in SQL. */
    fun isIn(row: ActionLogEntry): Boolean = isTarget(row.ca, row.cluster, row.node, row.hostname)

    fun isTarget(ca: CaFingerprint?, registration: ClusterId, node: String, hostname: String): Boolean {
        val here = if (ca != null) ca == cluster.ca else registration in cluster.registrations
        return here && (node in nodes || (hostname.isNotEmpty() && hostname == this.hostname))
    }
}
