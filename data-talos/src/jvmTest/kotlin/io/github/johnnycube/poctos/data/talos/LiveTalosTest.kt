package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock

/**
 * The gateway against a real Talos cluster: import the talosconfig named by `POCTOS_IT_TALOSCONFIG` (a throwaway cluster,
 * never a production one), then ask every member every question the machine screen asks. Skipped when the variable is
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
            }
        } finally {
            session.close()
        }
    }
}
