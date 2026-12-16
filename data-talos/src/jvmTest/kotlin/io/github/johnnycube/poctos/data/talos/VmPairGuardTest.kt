package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.MachineWrites
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.taloskmp.client.ClusterMember
import io.github.johnnycube.taloskmp.client.EtcdMember
import io.github.johnnycube.taloskmp.client.MachineType
import io.github.johnnycube.taloskmp.client.TalosVersion
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** Each condition of [VmPairGuard] with a fault planted in it, alone: every one of them must refuse by itself. */
class VmPairGuardTest {
    private val directory = "/var/tmp/w1"
    private val ca = TestPki.pem(TestPki().ca)
    private val caSha256 = sha256(ca)
    private val control = "w1-0f532ee00d31"
    private val worker = "w1-7a1b2c3d4e5f"
    private val controlUuid = "1aeb7f35-4eb7-4fcb-9768-b2b3bb2234f6"
    private val workerUuid = "5d1c8a52-9f0e-4b7a-8c3d-0a1b2c3d4e5f"
    private val user = "user,id=n0,ipv6=off,hostfwd=tcp:127.0.0.1:36059-:50000,restrict=on"
    private val workerCable =
        "dgram,id=n1,local.type=unix,local.path=/var/tmp/w1/worker.sock,remote.type=unix,remote.path=/var/tmp/w1/control-plane.sock"

    /** What the script of talos-kmp started on 16 December 2026, with the names of this test. */
    private val controlQemu = (
        "qemu-system-x86_64 -name $control -machine q35,accel=kvm -cpu host -smp 2 -m 2048 -smbios type=1,uuid=$controlUuid " +
            "-drive file=/var/tmp/w1/disk.qcow2,if=virtio,format=qcow2,discard=unmap -netdev $user -device virtio-net-pci,netdev=n0 " +
            "-netdev dgram,id=n1,local.type=unix,local.path=/var/tmp/w1/control-plane.sock," +
            "remote.type=unix,remote.path=/var/tmp/w1/worker.sock -device virtio-net-pci,netdev=n1,mac=52:54:00:00:03:02,addr=0x8 " +
            "-device virtio-rng-pci -display none -serial none -monitor none " +
            "-qmp unix:/var/tmp/w1/qmp.sock,server=on,wait=off -pidfile /var/tmp/w1/qemu.pid -daemonize"
        ).split(' ')
    private val workerQemu = (
        "qemu-system-x86_64 -name $worker -machine q35,accel=kvm -cpu host -smp 2 -m 2048 -smbios type=1,uuid=$workerUuid " +
            "-drive file=/var/tmp/w1/worker/disk.qcow2,if=virtio,format=qcow2,discard=unmap -netdev $workerCable " +
            "-device virtio-net-pci,netdev=n1,mac=52:54:00:00:03:03,addr=0x8 -device virtio-rng-pci " +
            "-display none -serial none -monitor none " +
            "-qmp unix:/var/tmp/w1/worker/qmp.sock,server=on,wait=off -pidfile /var/tmp/w1/worker/qemu.pid -daemonize"
        ).split(' ')
    private val runText = text(controlQemu, workerQemu)
    private val run = VmPair.parse(runText, directory)
    private val running = mapOf(4242L to controlQemu, 4343L to workerQemu)

    private val target = WriteTarget("10.0.3.3", worker, controlPlane = false)
    private val reboot = MachineWrite("10.0.3.3", MachineAction.Reboot)
    private val attempt = VmAttempt(setOf("127.0.0.1:36059"), listOf(caSha256), target, MachineAction.Reboot, reboot)

    private val controlMember = member(control, MachineType.CONTROL_PLANE, "10.0.2.15", "10.0.3.2")
    private val workerMember = member(worker, MachineType.WORKER, "10.0.3.3")
    private val etcd = etcd(control, "10.0.3.2")
    private val talos = version()
    private val controlFacts = VmPairFacts.Machine(control, controlUuid, talos)
    private val workerFacts = VmPairFacts.Machine(worker, workerUuid, talos)
    private val good = VmPairFacts(listOf(workerMember, controlMember), listOf(etcd), controlFacts, workerFacts)

    private fun sha256(pem: String): String = MessageDigest.getInstance("SHA-256")
        .digest(Certificates.certificates(pem).first().encoded).joinToString("") { "%02x".format(it) }

    private fun text(controlCommand: List<String>, workerCommand: List<String>) =
        "hostname=$control\nuuid=$controlUuid\ncaSha256=$caSha256\nport=36059\nguestAddress=10.0.2.15\ntalos=v1.14.8\nrestrict=on\n" +
            "pid=4242\ncommand=${controlCommand.joinToString("\t")}\nworker.hostname=$worker\nworker.uuid=$workerUuid\n" +
            "worker.address=10.0.3.3\nworker.pid=4343\nworker.command=${workerCommand.joinToString("\t")}\n"

    private fun member(name: String, type: MachineType, vararg addresses: String) =
        ClusterMember(name, name, type, addresses.toList(), "Talos (v1.14.8)")

    private fun etcd(name: String, address: String) =
        EtcdMember(1u, name, false, listOf("https://$address:2380"), listOf("https://$address:2379"))

    private fun version(tag: String = "v1.14.8", platform: String = "metal") = TalosVersion(tag, "sha", "linux", "amd64", platform)

    private fun reasons(refusals: List<String>) = refusals.map { it.substringBefore(':') }

    @Test
    fun theWorkerMadeForTheRunMayBeWrittenTo() {
        assertEquals(emptyList(), VmPairGuard.attemptRefusals(run, attempt, emptySet(), running::get))
        assertEquals(emptyList(), VmPairGuard.clusterRefusals(run, good))
        val relayed = attempt.copy(endpoints = setOf("127.0.0.1:40001"))
        assertEquals(emptyList(), VmPairGuard.attemptRefusals(run, relayed, setOf(40001), running::get), "this run's own relay")
    }

    @Test
    fun eachFaultOfAnAttemptRefusesByItselfAndForItsOwnReason() {
        val plants = mapOf(
            "a LAN address as the endpoint" to ("endpoint" to attempt.copy(endpoints = setOf("192.168.10.10:50000"))),
            "a name as the endpoint" to ("endpoint" to attempt.copy(endpoints = setOf("localhost:36059"))),
            "a name that starts like the loopback" to ("endpoint" to attempt.copy(endpoints = setOf("127.0.0.1.example.org:36059"))),
            "another port of this computer" to ("endpoint" to attempt.copy(endpoints = setOf("127.0.0.1:50000"))),
            "a second endpoint elsewhere" to ("endpoint" to attempt.copy(endpoints = setOf("127.0.0.1:36059", "10.5.0.2:50000"))),
            "no endpoint" to ("endpoint" to attempt.copy(endpoints = emptySet())),
            "endpoints that do not read as such" to ("endpoint" to attempt.copy(endpoints = null)),
            "the CA of another cluster" to ("CA" to attempt.copy(caSha256 = listOf("b".repeat(64)))),
            "a second CA beside the run's" to ("CA" to attempt.copy(caSha256 = listOf(caSha256, "b".repeat(64)))),
            "no CA" to ("CA" to attempt.copy(caSha256 = emptyList())),
            "the control plane node" to ("target" to attempt.copy(target = WriteTarget("10.0.3.2", control, controlPlane = true))),
            "the control plane node's loopback under the worker's name" to
                ("target" to attempt.copy(target = target.copy(node = "127.0.0.1"))),
            "the worker's address under another name" to ("target" to attempt.copy(target = target.copy(hostname = control))),
            "the worker as a control plane node" to ("target" to attempt.copy(target = target.copy(controlPlane = true))),
            "a LAN machine" to ("target" to attempt.copy(target = target.copy(node = "192.168.10.10"))),
            "a send that does not say for which machine" to ("target" to attempt.copy(target = null, action = null)),
            "a ticket for the control plane node" to ("ticket" to attempt.copy(write = reboot.copy(node = "10.0.3.2"))),
            "a ticket for a LAN machine" to ("ticket" to attempt.copy(write = reboot.copy(node = "192.168.10.10"))),
            "a ticket for another action" to ("ticket" to attempt.copy(write = reboot.copy(action = MachineAction.Shutdown))),
            "a ticket that cannot be read" to ("ticket" to attempt.copy(write = null)),
        )
        for ((plant, expected) in plants) {
            val refusals = VmPairGuard.attemptRefusals(run, expected.second, emptySet(), running::get)
            assertEquals(listOf(expected.first), reasons(refusals), "$plant: $refusals")
        }
        val others = mapOf(
            "the control plane node's process is gone" to (running - 4242L),
            "the worker's process is gone" to (running - 4343L),
            "another program under the worker's process id" to (running + (4343L to listOf("sleep", "1000"))),
            "the worker with one option more" to (running + (4343L to workerQemu + "-snapshot")),
            "the two exchanged" to mapOf(4242L to workerQemu, 4343L to controlQemu),
        )
        for ((plant, processes) in others) {
            val refusals = VmPairGuard.attemptRefusals(run, attempt, emptySet(), processes::get)
            assertEquals(setOf("process"), reasons(refusals).toSet(), "$plant: $refusals")
        }
    }

    /** Machines that run as recorded are refused when the record itself is not what the script starts, whatever QEMU makes of it. */
    @Test
    fun aRecordWithAnyOtherOptionIsRefused() {
        fun control(from: String, to: String) = controlQemu.map { it.replace(from, to) } to workerQemu
        fun worker(from: String, to: String) = controlQemu to workerQemu.map { it.replace(from, to) }
        fun workerAnd(vararg more: String) = controlQemu to workerQemu + more
        val plants = mapOf(
            "the control plane node not cut off" to control(",restrict=on", ""),
            "a control plane node that says it is not" to control("restrict=on", "restrict=off"),
            "its port open to the LAN" to control("hostfwd=tcp:127.0.0.1", "hostfwd=tcp:0.0.0.0"),
            "another port forwarded" to control("36059", "36060"),
            "the proxy of the setup" to control("restrict=on", "restrict=on,guestfwd=tcp:10.0.2.100:3128-cmd:x"),
            "the worker on a bridge" to worker(workerCable, "bridge,id=n1,br=br0"),
            "the worker with a user network" to workerAnd("-netdev", user),
            "a second network by -nic" to workerAnd("-nic", "bridge,br=br0"),
            "a second network by --netdev, which QEMU takes as -netdev" to workerAnd("--netdev", "bridge,id=n2,br=br0"),
            "a second network by --nic" to workerAnd("--nic", "bridge,br=br0"),
            "a second network in one word" to workerAnd("-netdev=bridge,id=n2,br=br0"),
            "options from a file" to workerAnd("-readconfig", "/var/tmp/more"),
            "a device of this computer" to workerAnd("-device", "vfio-pci,host=01:00.0"),
            "a device of this computer by --device" to workerAnd("--device", "vfio-pci,host=01:00.0"),
            "a USB device of this computer" to workerAnd("-usbdevice", "host:1234:5678"),
            "a disk of this computer" to worker("/var/tmp/w1/worker/disk.qcow2", "/dev/sda"),
            "a second disk" to workerAnd("-hdb", "/dev/sda"),
            "a cable to somewhere else" to worker("remote.path=/var/tmp/w1/", "remote.path=/run/user/1000/"),
            "a cable without a control plane node on it" to worker("/var/tmp/w1/worker.sock", "/var/tmp/w1/other.sock"),
            "another machine as the worker" to worker(workerUuid, "5d1c8a52-9f0e-4b7a-8c3d-0a1b2c3d4e5e"),
            "another name" to worker("$worker", "talos-worker-2"),
            "an option missing" to (controlQemu to workerQemu - "-daemonize"),
            "the same options in another order" to
                (controlQemu to listOf("qemu-system-x86_64", "-daemonize") + workerQemu.drop(1).dropLast(1)),
        )
        for ((plant, commands) in plants) {
            val recorded = VmPair.parse(text(commands.first, commands.second), directory)
            val processes = mapOf(4242L to commands.first, 4343L to commands.second)
            val refusals = VmPairGuard.attemptRefusals(recorded, attempt, emptySet(), processes::get)
            assertEquals(listOf("command"), reasons(refusals), "$plant: $refusals")
        }
        val elsewhere = VmPairGuard.attemptRefusals(VmPair.parse(runText, "/var/tmp/other"), attempt, emptySet(), running::get)
        assertEquals(listOf("command", "command"), reasons(elsewhere), "the machines of another directory")
    }

    @Test
    fun eachFaultOfTheClusterRefusesByItselfAndForItsOwnReason() {
        val lanMember = member(control, MachineType.CONTROL_PLANE, "10.0.2.15", "192.168.10.10")
        val stranger = member("talos-worker-2", MachineType.WORKER, "192.168.10.22")
        val plants = mapOf(
            "a third machine" to ("members" to good.copy(members = good.members!! + stranger)),
            "a worker alone" to ("members" to good.copy(members = listOf(workerMember))),
            "the control plane node alone" to ("members" to good.copy(members = listOf(controlMember))),
            "members unreadable" to ("members" to good.copy(members = null)),
            "another worker" to ("members" to good.copy(members = listOf(controlMember, stranger))),
            "the worker under a second address" to
                ("members" to good.copy(members = listOf(controlMember, member(worker, MachineType.WORKER, "10.0.3.3", "192.168.10.22")))),
            "the worker at another address" to
                ("members" to good.copy(members = listOf(controlMember, member(worker, MachineType.WORKER, "10.0.3.4")))),
            "the worker as a control plane node" to
                ("members" to good.copy(members = listOf(controlMember, member(worker, MachineType.CONTROL_PLANE, "10.0.3.3")))),
            "the control plane node with a LAN address" to
                ("members" to good.copy(members = listOf(workerMember, lanMember))),
            "a second etcd member" to ("etcd" to good.copy(etcdMembers = listOf(etcd, etcd))),
            "etcd unreadable" to ("etcd" to good.copy(etcdMembers = null)),
            "the etcd member of another machine" to ("etcd" to good.copy(etcdMembers = listOf(etcd("talos-cp-1", "10.0.3.2")))),
            "the etcd member elsewhere" to ("etcd" to good.copy(etcdMembers = listOf(etcd(control, "192.168.10.10")))),
            "an etcd member that names no address" to
                ("etcd" to good.copy(etcdMembers = listOf(EtcdMember(1u, control, false, emptyList(), emptyList())))),
            "another hostname of the worker" to ("hostname" to good.copy(worker = workerFacts.copy(hostname = "talos-worker-2"))),
            "the worker's hostname unreadable" to ("hostname" to good.copy(worker = workerFacts.copy(hostname = null))),
            "another hostname of the control plane node" to
                ("hostname" to good.copy(controlPlane = controlFacts.copy(hostname = "talos-cp-1"))),
            "another UUID of the worker" to ("UUID" to good.copy(worker = workerFacts.copy(uuid = controlUuid))),
            "the worker's UUID unreadable" to ("UUID" to good.copy(worker = workerFacts.copy(uuid = null))),
            "another UUID of the control plane node" to ("UUID" to good.copy(controlPlane = controlFacts.copy(uuid = workerUuid))),
            "another Talos on the worker" to ("version" to good.copy(worker = workerFacts.copy(version = version(tag = "v1.14.7")))),
            "the worker on another platform" to
                ("version" to good.copy(worker = workerFacts.copy(version = version(platform = "nocloud")))),
            "the worker's version unreadable" to ("version" to good.copy(worker = workerFacts.copy(version = null))),
            "the control plane node's version unreadable" to ("version" to good.copy(controlPlane = controlFacts.copy(version = null))),
        )
        for ((plant, expected) in plants) {
            val refusals = VmPairGuard.clusterRefusals(run, expected.second)
            assertEquals(listOf(expected.first), reasons(refusals), "$plant: $refusals")
        }
    }

    @Test
    fun aRunFileWithALineMissingTwiceUnknownOrMalformedIsNoRun() {
        val lines = runText.trim().lines()
        for (line in lines) {
            val key = line.substringBefore('=')
            assertFailsWith<IllegalArgumentException>("without $key") { VmPair.parse((lines - line).joinToString("\n"), directory) }
            assertFailsWith<IllegalArgumentException>("$key twice") { VmPair.parse((lines + line).joinToString("\n"), directory) }
            assertFailsWith<IllegalArgumentException>("$key empty") { VmPair.parse((lines - line + "$key=").joinToString("\n"), directory) }
        }
        for (wrong in listOf(
            runText.replace("restrict=on\n", "restrict=off\n"),
            runText.replace("worker.address=10.0.3.3", "worker.address=192.168.10.22"),
            runText.replace("worker.hostname=$worker", "worker.hostname=talos-worker-2"),
            runText.replace("worker.hostname=$worker", "worker.hostname=$control"),
            runText.replace("worker.uuid=$workerUuid", "worker.uuid=$controlUuid"),
            runText.replace("worker.pid=4343", "worker.pid=4242"),
            runText.replace("command=qemu", "command=sleep\tqemu"),
            runText + "extra=1\n",
            // The run file of one machine alone, as the script writes it without --worker.
            lines.filterNot { it.startsWith("worker.") }.joinToString("\n"),
            "",
        )) {
            assertFailsWith<IllegalArgumentException>(wrong) { VmPair.parse(wrong, directory) }
        }
    }

    private class Channel : MachineWrites {
        val tickets = mutableListOf<WriteTicket>()

        override suspend fun send(ticket: WriteTicket): WriteResult = WriteResult.Accepted("x").also { tickets += ticket }
    }

    /** What one ticket for [pem] at [endpoint] leads to: the result, the tickets that went on, and how often the cluster was asked. */
    private suspend fun send(
        endpoint: String = "127.0.0.1:36059",
        pem: String = ca,
        runFile: () -> VmPair = { run },
        processes: () -> Map<Long, List<String>> = { running },
        facts: VmPairFacts = good,
        confirmed: WriteTarget? = target,
        write: MachineWrite = reboot,
        time: TestTimeSource = TestTimeSource(),
        asking: () -> Unit = {},
    ): Triple<WriteResult, Int, Int> {
        val operator = TalosRoles(setOf(TalosRole.OPERATOR))
        val cluster = Fixtures.cluster(id = "pair", endpoints = listOf(endpoint), roles = operator).trusting(pem)
        val authority = TestWriteAuthority(clusters = FakeClusterRepository(listOf(cluster)))
        val ticket = authority.ticket(ClusterId("pair"), write)
        val channel = Channel()
        val refused = mutableListOf<String>()
        var asked = 0
        var leaving = 0
        val writes = VmPairWrites(
            channel = channel,
            runFile = runFile,
            doors = { emptySet() },
            process = { processes()[it] },
            ask = { _, _ ->
                asked++
                asking()
                facts
            },
            refused = refused,
            onLeaving = { leaving++ },
            time = time,
        )
        val result = if (confirmed == null) {
            writes.send(ticket)
        } else {
            withContext(ConfirmedMachine(confirmed, MachineAction.Reboot)) { writes.send(ticket) }
        }
        assertEquals(channel.tickets.size, leaving)
        assertEquals(channel.tickets.isEmpty(), refused.isNotEmpty(), "a refusal says why")
        return Triple(result, channel.tickets.size, asked)
    }

    @Test
    fun onlyATicketTheGuardAllowsReachesTheWriteChannel() = runTest {
        assertEquals(Triple(WriteResult.Accepted("x"), 1, 1), send())
        val no = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        // Refused on this computer, with nobody asked: the endpoint may be anyone's.
        assertEquals(Triple(no, 0, 0), send(endpoint = "192.168.10.10:50000"))
        assertEquals(Triple(no, 0, 0), send(pem = TestPki.pem(TestPki().ca)))
        assertEquals(Triple(no, 0, 0), send(pem = ca + TestPki.pem(TestPki().ca)))
        assertEquals(Triple(no, 0, 0), send(confirmed = null))
        assertEquals(Triple(no, 0, 0), send(confirmed = WriteTarget("10.0.3.2", control, controlPlane = true)))
        assertEquals(Triple(no, 0, 0), send(processes = { emptyMap() }))
        assertEquals(Triple(no, 0, 0), send(runFile = { error("no such file") }))
        // Refused on what the cluster answered.
        assertEquals(Triple(no, 0, 1), send(facts = good.copy(members = null)))
        assertEquals(Triple(no, 0, 1), send(facts = good.copy(worker = workerFacts.copy(uuid = null))))
    }

    /** The review's plant: the send names the worker, the ticket another machine. What counts is what the ticket holds. */
    @Test
    fun aTicketForAnotherMachineThanTheConfirmedWorkerIsRefusedBeforeTheChannel() = runTest {
        val no = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        for (node in listOf("10.0.3.2", "10.0.2.15", "127.0.0.1", "192.168.10.10")) {
            assertEquals(Triple(no, 0, 0), send(write = reboot.copy(node = node)), node)
        }
        assertEquals(Triple(no, 0, 0), send(write = reboot.copy(action = MachineAction.Shutdown)))
    }

    @Test
    fun answersThatAgedAndAMachineThatEndedMeanwhileSendNothing() = runTest {
        val no = WriteResult.NotSent(NotSentReason.TICKET_REFUSED)
        val time = TestTimeSource()
        assertEquals(Triple(no, 0, 1), send(time = time, asking = { time += 4.seconds }))
        var processes = running
        assertEquals(Triple(no, 0, 1), send(processes = { processes }, asking = { processes = running - 4343L }))
    }

    @Test
    fun theTalosconfigIsTheOperatorOfTheRunsOwnPort() {
        val endpoint = listOf("127.0.0.1:36059")
        val node = listOf("127.0.0.1")
        val operator = TalosRoles(setOf(TalosRole.OPERATOR))
        assertNull(LiveVmCluster.problem(endpoint, node, operator))
        for (wrong in listOf(emptyList(), listOf("192.168.10.10:50000"), listOf("localhost:36059"), endpoint + "10.5.0.2:50000")) {
            assertNotNull(LiveVmCluster.problem(wrong, node, operator), "$wrong")
        }
        for (wrong in listOf(emptyList(), listOf("10.0.3.3"), node + "192.168.10.10")) {
            assertNotNull(LiveVmCluster.problem(endpoint, wrong, operator), "$wrong")
        }
        for (wrong in listOf(emptySet(), setOf(TalosRole.READER), setOf(TalosRole.OPERATOR, TalosRole.ADMIN))) {
            assertNotNull(LiveVmCluster.problem(endpoint, node, TalosRoles(wrong)), "$wrong")
        }
    }
}
