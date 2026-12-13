package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The gateway against a real Talos cluster: import the talosconfig named by `POCTOS_IT_TALOSCONFIG` through
 * [LiveCluster] (a throwaway cluster, never a production one), then ask every member every question the machine screen
 * and its areas ask, and follow the logs of its services and its kernel log to their first lines. Skipped when the
 * variable is empty, so CI skips it. [LiveCluster.Read] hands out reads only. Prints the outcomes, never the
 * talosconfig.
 */
class LiveTalosTest {
    @Test
    fun everyCallAgainstEveryMember() = runBlocking<Unit> {
        val live = LiveCluster.read()
        println("context ${live.name}: roles ${live.roles.names}, advice ${live.roles.advice}")
        val session = live.api
        try {
            val members = session.members(live.defaultNode)
            println("members: $members")
            val list = (members as Outcome.Success).value
            assertTrue(list.isNotEmpty())
            for (member in list) {
                println("${member.hostname} ${member.machineType} ${member.node}")
                println("  version ${session.version(member.node)}")
                println("  status ${session.machineStatus(member.node)}")
                val services = session.services(member.node)
                println("  services ${(services as? Outcome.Success)?.value?.map { "${it.id}=${it.state}/${it.health}" } ?: services}")
                println("  memory ${session.memory(member.node)}")
                println("  load ${session.loadAverage(member.node)}")
                if (member.machineType.isControlPlane) {
                    println("  etcd members ${session.etcdMembers(member.node)}")
                    println("  etcd status ${session.etcdStatus(member.node)}")
                }
                // P3-1 to P3-3, each enough with os:reader: a refusal here means the reader role cannot show them.
                val disks = session.disks(member.node)
                println("  disks ${(disks as? Outcome.Success)?.value?.map { "${it.devPath} ${it.sizeBytes} ${it.transport}" } ?: disks}")
                val links = session.networkLinks(member.node)
                println("  links ${(links as? Outcome.Success)?.value?.map { "${it.id}=${it.state}/${it.hardwareType}" } ?: links}")
                val addresses = session.networkAddresses(member.node)
                println("  addresses ${(addresses as? Outcome.Success)?.value?.map { "${it.address}@${it.linkName}" } ?: addresses}")
                val mounts = session.mounts(member.node)
                println("  mounts ${(mounts as? Outcome.Success)?.value?.map { "${it.target}<-${it.source} ${it.filesystem}" } ?: mounts}")
                for (answer in listOf(disks, links, addresses, mounts)) assertTrue(answer is Outcome.Success, "$answer")
                assertTrue((links as Outcome.Success).value.isNotEmpty() && (addresses as Outcome.Success).value.isNotEmpty())
                // P2-8: every control plane node names the cluster's Kubernetes endpoint; whether a worker does is printed only.
                val kubernetes = session.kubernetesEndpoint(member.node)
                val apiServerPort = session.apiServerPort(member.node, member.id)
                println("  kubernetes $kubernetes, API server port $apiServerPort")
                if (member.machineType.isControlPlane) {
                    val named = (kubernetes as Outcome.Success).value
                    assertTrue(named != null && KubernetesServer.of(named.host, named.port) != null, "$kubernetes")
                    assertTrue((apiServerPort as Outcome.Success).value != null, "$apiServerPort")
                }
                assertTrue(services is Outcome.Success, "$services")
                val ids = (services as Outcome.Success).value.map { it.id }
                for (busy in BUSY.filterIsInstance<LogSource.Service>()) assertTrue(busy.id in ids, "${busy.id} not in $ids")
                for (source in ids.map(LogSource::Service) + LogSource.Kernel) {
                    val first = firstLines(session.log(member.node, source, tailLines = 3))
                    println("  log $source: ${first.map { (it as? LogEvent.Line)?.line?.text?.take(80) ?: it }}")
                    assertTrue(first.isNotEmpty() && first.all { it is LogEvent.Line }, "$source: $first")
                    if (source in BUSY) assertEquals(3, first.size, "$source has written more than three lines since its start: $first")
                }
            }
        } finally {
            live.close()
        }
    }

    /**
     * The first three events of a followed log, or what came within ten seconds. A quiet service has written fewer: trustd
     * on a control plane that no machine asked for a certificate since its start has one line (Talos 1.14.7), and a
     * followed log then waits for the next one. The node's last lines, at least one, and no failure or end, are the answer;
     * for the [BUSY] logs exactly three.
     */
    private suspend fun firstLines(log: Flow<LogEvent>): List<LogEvent> {
        val events = mutableListOf<LogEvent>()
        withTimeoutOrNull(10.seconds) { log.take(3).collect { events += it } }
        return events
    }

    private companion object {
        /**
         * Logs that have written more than three lines on every node by the time it answers: the kernel's from its boot,
         * machined's and apid's from their start. For them a tail of three is three lines, so a gateway that delivers
         * fewer fails here, which the quiet services' "at least one" would let through (P2 review).
         */
        val BUSY = setOf(LogSource.Kernel, LogSource.Service("machined"), LogSource.Service("apid"))
    }
}
