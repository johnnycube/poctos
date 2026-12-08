package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * The gateway against a real Talos cluster: import the talosconfig named by `POCTOS_IT_TALOSCONFIG` (a throwaway cluster,
 * never a production one), then ask every member every question the machine screen and its areas ask, and follow the
 * logs of its services and its kernel log to their first lines. Skipped when the variable is
 * empty, so CI skips it. Prints the outcomes, never the talosconfig.
 */
class LiveTalosTest {
    @Test
    fun everyCallAgainstEveryMember() = runBlocking<Unit> {
        val path = System.getenv("POCTOS_IT_TALOSCONFIG").orEmpty()
        assumeTrue("POCTOS_IT_TALOSCONFIG is not set", path.isNotEmpty())
        val preview = (
            TalosconfigImport(Clock.System, Dispatchers.IO).read(TalosconfigText(SecretValue(File(path).readText()))) as Outcome.Success
            ).value
        val context = preview.contexts.first { it.name == preview.currentContext }
        assertTrue(context.importable, "issues: ${context.issues}")
        println("context ${context.name}: roles ${context.roles.names}, advice ${context.roles.advice}")
        val credentials = checkNotNull(context.credentials)
        val cluster = Fixtures.cluster(endpoints = context.endpoints, nodes = context.nodes).copy(caPem = credentials.caPem)
        val session = (
            TalosSessionFactory(Dispatchers.IO).create(cluster) {
                Outcome.Success(VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem))
            } as Outcome.Success
            ).value
        try {
            val members = session.members(cluster.defaultNode)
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
                val ids = (services as? Outcome.Success)?.value?.map { it.id }.orEmpty()
                for (source in ids.map(LogSource::Service) + LogSource.Kernel) {
                    val first = firstLines(session.log(member.node, source, tailLines = 3))
                    println("  log $source: ${first.map { (it as? LogEvent.Line)?.line?.text?.take(80) ?: it }}")
                    assertTrue(first.isNotEmpty() && first.all { it is LogEvent.Line }, "$source: $first")
                }
            }
        } finally {
            session.close()
        }
    }

    /** The first three events of a followed log: a running service has written at least that much since its start. */
    private suspend fun firstLines(log: Flow<LogEvent>): List<LogEvent> = withTimeout(10.seconds) { log.take(3).toList() }
}
