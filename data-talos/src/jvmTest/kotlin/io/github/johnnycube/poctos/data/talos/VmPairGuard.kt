package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.write.ConfirmedServer
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.client.ClusterMember
import io.github.johnnycube.taloskmp.client.EtcdMember
import io.github.johnnycube.taloskmp.client.MachineType
import io.github.johnnycube.taloskmp.client.TalosVersion
import kotlinx.coroutines.currentCoroutineContext
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The one way poctos's own writes may really reboot or shut down a machine: the worker of the two throwaway machines that
 * talos-kmp's `compatibility/talos_vm.py create DIR --worker` made in QEMU on this computer, and nothing else. It is apart from
 * [LiveWriteGuard], whose rule (every node in docker, where Talos refuses the writes) stays as it is for every other live
 * test. talos-kmp's `VmWriteGuard` for two machines and on poctos's chain: the same conditions, and the target.
 *
 * What the machines must be comes from the script's run file ([VmPair]), never from the cluster or the talosconfig. What is
 * there is read anew right before each write. Every condition must hold; what is missing or cannot be read refuses.
 */
internal object VmPairGuard {
    /** The control plane node's own loopback: how its apid is asked about itself. */
    const val CONTROL_PLANE = "127.0.0.1"

    /** How old the answers may be when the write goes on to the write channel. */
    val FRESH: Duration = 3.seconds

    /**
     * Why [attempt] may not leave, as far as this computer can tell without asking anyone: where it would go, what it would
     * trust, for which machine, and whether the two QEMU processes are the ones the script started. [doors] are the ports
     * of this run's own relays, which lead to the run's port and nowhere else.
     */
    fun attemptRefusals(run: VmPair, attempt: VmAttempt, doors: Set<Int>, process: (Long) -> List<String>?): List<String> = buildList {
        val allowed = (doors + run.port).map { "127.0.0.1:$it" }
        if (attempt.endpoints.isNullOrEmpty() || attempt.endpoints.any { it !in allowed }) {
            add("endpoint: ${attempt.endpoints} is not the run's port on 127.0.0.1 alone")
        }
        if (attempt.caSha256 != listOf(run.caSha256)) add("CA: ${attempt.caSha256} is not the CA made for this run")
        if (attempt.target != WriteTarget(run.worker.address, run.worker.hostname, controlPlane = false)) {
            add("target: ${attempt.target} is not the worker made for this run")
        }
        addAll(processRefusals(run, process))
    }

    /**
     * Whether the processes of the run file are the QEMUs the script started, by their whole command lines, and whether those
     * are the two machines with their networks alone: the cable between them, and for the control plane node QEMU's user
     * network, cut off, with apid's port on 127.0.0.1.
     */
    fun processRefusals(run: VmPair, process: (Long) -> List<String>?): List<String> = buildList {
        val user = "user,id=n0,ipv6=off,hostfwd=tcp:127.0.0.1:${run.port}-:50000,restrict=on"
        val networks = mapOf(
            run.controlPlane to listOf(user, cable(run.directory, "control-plane", "worker")),
            run.worker to listOf(cable(run.directory, "worker", "control-plane")),
        )
        for ((machine, expected) in networks) {
            if (process(machine.pid) != machine.command) {
                add("process: ${machine.pid} is not the QEMU the script started for ${machine.hostname}")
                continue
            }
            if (after(machine.command, "-smbios") != listOf("type=1,uuid=${machine.uuid}")) add("machine: QEMU runs another one")
            val found = NETWORK_OPTIONS.flatMap { after(machine.command, it) }
            if (found != expected) add("network: $found of ${machine.hostname} is not $expected")
            val devices = after(machine.command, "-device").map { it.substringBefore(',') }
            if (devices.any { it !in DEVICES }) add("device: $devices of ${machine.hostname} has more than $DEVICES")
        }
    }

    /** Why the cluster that answers at the attempt's endpoint is not the run's two machines; empty when it is. */
    fun clusterRefusals(run: VmPair, seen: VmPairFacts): List<String> = buildList {
        val members = seen.members?.map { Triple(it.hostname, it.machineType, it.addresses) }?.sortedBy { it.first }
        val expected = listOf(
            Triple(run.controlPlane.hostname, MachineType.CONTROL_PLANE, listOf(run.guestAddress, run.controlPlane.address)),
            Triple(run.worker.hostname, MachineType.WORKER, listOf(run.worker.address)),
        ).sortedBy { it.first }
        if (members != expected) add("members: ${members ?: "unreadable"} is not $expected")
        val etcd = seen.etcdMembers?.singleOrNull()
        when {
            etcd == null -> add("etcd: ${seen.etcdMembers?.size ?: "unreadable"}, not one member")
            etcd.hostname != run.controlPlane.hostname -> add("etcd: the one member is called ${etcd.hostname}")
            (etcd.peerUrls + etcd.clientUrls).let { urls -> urls.isEmpty() || urls.any { hostOf(it) != run.controlPlane.address } } ->
                add("etcd: ${etcd.peerUrls + etcd.clientUrls} is not at ${run.controlPlane.address}")
        }
        for ((machine, facts) in listOf(run.controlPlane to seen.controlPlane, run.worker to seen.worker)) {
            if (facts.hostname != machine.hostname) add("hostname: ${facts.hostname} is not ${machine.hostname}, made for this run")
            if (facts.uuid != machine.uuid) add("UUID: ${facts.uuid} is not that of ${machine.hostname}")
            if (facts.version?.platform != "metal" || facts.version.tag != run.talos) {
                add("version: ${facts.version?.tag} on ${facts.version?.platform} is not ${run.talos} on metal")
            }
        }
    }

    private fun cable(directory: String, mine: String, other: String) =
        "dgram,id=n1,local.type=unix,local.path=$directory/$mine.sock,remote.type=unix,remote.path=$directory/$other.sock"

    private fun after(command: List<String>, option: String): List<String> =
        command.zipWithNext().filter { it.first == option }.map { it.second }

    private fun hostOf(url: String): String? = runCatching { java.net.URI(url).host }.getOrNull()

    private val NETWORK_OPTIONS = listOf("-netdev", "-nic", "-net")

    /** Nothing that could hand the machine a network or another device of this computer. */
    private val DEVICES = setOf("virtio-net-pci", "virtio-rng-pci")
}

/** One of the two machines as the script made it. [address] is its own on the cable between them. */
internal data class VmMachine(val hostname: String, val uuid: String, val address: String, val pid: Long, val command: List<String>)

/** What the script made for this run. Every line must be there once and have its form, or there is no run. */
internal class VmPair private constructor(
    val controlPlane: VmMachine,
    val worker: VmMachine,
    val caSha256: String,
    val port: Int,
    /** The control plane node's address in QEMU's user network, which exists inside that QEMU process only. */
    val guestAddress: String,
    val talos: String,
    /** The run file's own directory, which holds the ends of the cable. */
    val directory: String,
) {
    companion object {
        /** The script's fixed address of the control plane node on the cable. */
        const val CONTROL_PLANE_ADDRESS = "10.0.3.2"

        private val HOSTNAME = Regex("""w1-[0-9a-f]{12}""")
        private val UUID = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}""")
        private val PID = Regex("""[1-9]\d*""")

        /** QEMU's arguments, parted by tabs. */
        private val COMMAND = Regex("""qemu-system-x86_64(\t[^\t]+)+""")
        private val FORMS = mapOf(
            "hostname" to HOSTNAME,
            "uuid" to UUID,
            "caSha256" to Regex("""[0-9a-f]{64}"""),
            "port" to Regex("""[1-9]\d{3,4}"""),
            "guestAddress" to Regex("""10\.0\.2\.15"""),
            "talos" to Regex("""v\d+\.\d+\.\d+"""),
            "restrict" to Regex("on"),
            "pid" to PID,
            "command" to COMMAND,
            "worker.hostname" to HOSTNAME,
            "worker.uuid" to UUID,
            "worker.address" to Regex("""10\.0\.3\.3"""),
            "worker.pid" to PID,
            "worker.command" to COMMAND,
        )

        /** @throws IllegalArgumentException when anything is missing, twice, unknown, malformed or the same for both. */
        fun parse(text: String, directory: String): VmPair {
            val lines = text.lines().filter { it.isNotEmpty() }.map { it.substringBefore('=') to it.substringAfter('=', "") }
            require(lines.map { it.first }.sorted() == FORMS.keys.sorted()) { "the run file has not each line once" }
            val values = lines.toMap()
            for ((name, form) in FORMS) require(form.matches(values.getValue(name))) { "the run file's $name is malformed" }
            fun machine(prefix: String, address: String) = VmMachine(
                hostname = values.getValue("${prefix}hostname"),
                uuid = values.getValue("${prefix}uuid"),
                address = address,
                pid = values.getValue("${prefix}pid").toLong(),
                command = values.getValue("${prefix}command").split('\t'),
            )
            val controlPlane = machine("", CONTROL_PLANE_ADDRESS)
            val worker = machine("worker.", values.getValue("worker.address"))
            require(controlPlane.hostname != worker.hostname && controlPlane.uuid != worker.uuid && controlPlane.pid != worker.pid) {
                "the run file names one machine twice"
            }
            return VmPair(
                controlPlane = controlPlane,
                worker = worker,
                caSha256 = values.getValue("caSha256"),
                port = values.getValue("port").toInt(),
                guestAddress = values.getValue("guestAddress"),
                talos = values.getValue("talos"),
                directory = directory,
            )
        }
    }
}

/** Where a write is about to go: the endpoints and the CA its ticket was confirmed with, and the machine. */
internal data class VmAttempt(val endpoints: Set<String>?, val caSha256: List<String>, val target: WriteTarget?) {
    companion object {
        fun of(server: ConfirmedServer, target: WriteTarget?) = VmAttempt(server.endpoints, fingerprints(server.caPem), target)

        private fun fingerprints(pem: String?): List<String> = CertificateFactory.getInstance("X.509")
            .generateCertificates(pem.orEmpty().byteInputStream())
            .map { certificate -> MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) } }
    }
}

/** What the cluster at the attempt's endpoint answers right now; null is what could not be read. */
internal data class VmPairFacts(
    val members: List<ClusterMember>?,
    val etcdMembers: List<EtcdMember>?,
    val controlPlane: Machine,
    val worker: Machine,
) {
    /** One machine's own word: its name, the SMBIOS UUID as Talos reads it from the firmware, and its Talos. */
    data class Machine(val hostname: String?, val uuid: String?, val version: TalosVersion?)
}

/**
 * The machine a send was called for. A ticket does not show its node, so the caller of `SendMachineWrite` puts the target it
 * passes there into the coroutine's context; the write channel then holds the write to the ticket's own.
 */
internal class ConfirmedMachine(val target: WriteTarget) : AbstractCoroutineContextElement(ConfirmedMachine) {
    companion object Key : CoroutineContext.Key<ConfirmedMachine>
}

/**
 * The session's write port in a live test on the two machines: every ticket is judged by [VmPairGuard] on a run file, processes
 * and answers read for it alone, and goes on to [channel], the app's real write channel, only when nothing speaks against
 * it. [onLeaving] runs then, right before. What it refuses is in [refused], and nothing was sent.
 */
internal class VmPairWrites(
    private val channel: MachineWrites,
    private val runFile: () -> VmPair,
    private val doors: () -> Set<Int>,
    private val process: (Long) -> List<String>?,
    private val ask: suspend (VmPair, ConfirmedServer) -> VmPairFacts,
    private val refused: MutableList<String>,
    private val onLeaving: () -> Unit = {},
    private val time: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : MachineWrites {
    override suspend fun send(ticket: WriteTicket): WriteResult {
        val refusals = judge(ticket.server, currentCoroutineContext()[ConfirmedMachine]?.target)
        if (refusals.isNotEmpty()) {
            refused += refusals
            return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        }
        onLeaving()
        return channel.send(ticket)
    }

    private suspend fun judge(server: ConfirmedServer, target: WriteTarget?): List<String> {
        val started = time.markNow()
        val run = try {
            runFile()
        } catch (e: Exception) {
            return listOf("run file: ${e.message}")
        }
        // Nobody is even asked before this computer's side holds: the endpoint may be anyone's.
        VmPairGuard.attemptRefusals(run, VmAttempt.of(server, target), doors(), process).ifEmpty { null }?.let { return it }
        VmPairGuard.clusterRefusals(run, ask(run, server)).ifEmpty { null }?.let { return it }
        if (started.elapsedNow() > VmPairGuard.FRESH) return listOf("age: the answers took ${started.elapsedNow()}")
        return VmPairGuard.processRefusals(run, process)
    }
}
