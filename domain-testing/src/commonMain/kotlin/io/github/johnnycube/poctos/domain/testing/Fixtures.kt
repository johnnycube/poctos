package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.CertificateSummary
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.ContextCredentials
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.MachineStatus
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.ServiceHealth
import io.github.johnnycube.poctos.domain.model.ServiceStatus
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.UnmetCondition
import io.github.johnnycube.poctos.domain.model.VaultSecret
import kotlin.time.Instant

/** Small, readable test data. Every value looks like what a Talos v1.14 cluster answers. */
object Fixtures {
    val addedAt: Instant = Instant.parse("2026-12-01T09:00:00Z")
    val fingerprint: CaFingerprint = CaFingerprint("3f".repeat(32))

    fun roles(vararg roles: TalosRole): TalosRoles = TalosRoles(roles.toSet())

    fun cluster(
        id: String = "lab",
        name: String = "lab",
        endpoints: List<String> = listOf("192.168.10.11", "192.168.10.12"),
        nodes: List<String> = listOf("192.168.10.11"),
        roles: TalosRoles = roles(TalosRole.READER),
    ): TalosCluster = TalosCluster(
        id = ClusterId(id),
        name = name,
        endpoints = endpoints,
        nodes = nodes,
        caPem = "-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----\n",
        caFingerprint = fingerprint,
        identity = IdentitySummary(roles, Instant.parse("2027-12-01T09:00:00Z"), KeyAlgorithm.ED25519),
        addedAt = addedAt,
    )

    fun identity(): VaultSecret.TalosIdentity =
        VaultSecret.TalosIdentity("-----BEGIN CERTIFICATE-----\nCRT\n-----END CERTIFICATE-----\n", SecretValue("KEY"))

    fun context(
        name: String = "lab",
        roles: TalosRoles = roles(TalosRole.READER),
        issues: List<ImportIssue> = emptyList(),
        endpoints: List<String> = listOf("192.168.10.11"),
    ): ContextPreview = ContextPreview(
        name = name,
        endpoints = endpoints,
        nodes = listOf("192.168.10.11"),
        caFingerprint = fingerprint,
        certificate = CertificateSummary(
            roles = roles,
            commonName = "poctos",
            notBefore = Instant.parse("2026-12-01T09:00:00Z"),
            notAfter = Instant.parse("2027-12-01T09:00:00Z"),
            keyAlgorithm = KeyAlgorithm.ED25519,
        ),
        issues = issues,
        credentials = ContextCredentials("CA PEM", "CRT PEM", SecretValue("KEY PEM")),
    )

    fun member(hostname: String, address: String, type: MachineType = MachineType.WORKER, version: String = "v1.14.7"): ClusterMember =
        ClusterMember(
            id = hostname,
            hostname = hostname,
            machineType = type,
            addresses = listOf(address),
            operatingSystem = "Talos ($version)",
        )

    fun version(tag: String = "v1.14.7"): TalosVersion = TalosVersion(tag, "a1b2c3d", "linux", "amd64", "metal")

    fun runningStatus(): MachineStatus = MachineStatus(MachineStage.RUNNING, ready = true, unmetConditions = emptyList())

    fun notReady(vararg conditions: Pair<String, String>): MachineStatus =
        MachineStatus(MachineStage.RUNNING, ready = false, unmetConditions = conditions.map { UnmetCondition(it.first, it.second) })

    fun service(id: String, state: String = "Running", health: ServiceHealth = ServiceHealth.HEALTHY, message: String = ""): ServiceStatus =
        ServiceStatus(id, state, health, message, Instant.parse("2026-12-05T08:00:00Z"))

    /** The services of a worker. */
    fun services(): List<ServiceStatus> = listOf(
        service("apid"),
        service("containerd"),
        service("cri"),
        service("kubelet"),
        service("machined", health = ServiceHealth.UNKNOWN),
        service("syslogd", health = ServiceHealth.UNKNOWN),
        service("trustd"),
        service("udevd", health = ServiceHealth.UNKNOWN),
    )

    fun controlPlaneServices(): List<ServiceStatus> = (services() + service("etcd")).sortedBy { it.id }

    fun memory(totalGib: Double = 8.0, availableGib: Double = 5.0): MemoryUsage = MemoryUsage(
        totalBytes = (totalGib * GIB).toLong(),
        availableBytes = (availableGib * GIB).toLong(),
        freeBytes = (availableGib * GIB * 0.6).toLong(),
    )

    fun load(load1: Double = 0.42, load5: Double = 0.38, load15: Double = 0.31): LoadAverage = LoadAverage(load1, load5, load15)

    fun etcdMember(id: ULong, hostname: String, address: String): EtcdMember =
        EtcdMember(
            id,
            hostname,
            isLearner = false,
            peerUrls = listOf("https://$address:2380"),
            clientUrls = listOf("https://$address:2379"),
        )

    fun etcdStatus(memberId: ULong, leaderId: ULong, errors: List<String> = emptyList()): EtcdMemberStatus = EtcdMemberStatus(
        memberId = memberId,
        leaderId = leaderId,
        dbSizeBytes = 41_943_040,
        dbSizeInUseBytes = 28_311_552,
        raftIndex = 1_204_811,
        raftTerm = 7,
        isLearner = false,
        errors = errors,
    )

    /** What the logs of a machine with [services] hold: each service's log and the kernel log. */
    fun logs(services: List<ServiceStatus>): Map<LogSource, List<String>> =
        services.associate { LogSource.Service(it.id) to serviceLog(it.id) } + (LogSource.Kernel to kernelLog())

    /** About forty lines in the format the service writes, a minute apart. */
    fun serviceLog(id: String, lines: Int = 40): List<String> = List(lines) { index ->
        val time = "09:${(14 + index / 60).toString().padStart(2, '0')}:${(index % 60).toString().padStart(2, '0')}"
        when (id) {
            "kubelet" -> when (index % 4) {
                0 -> "I1208 $time.118213    1873 kubelet.go:2412] \"SyncLoop (PLEG): event for pod\" pod=\"kube-system/kube-proxy-7xk2p\""
                1 -> "I1208 $time.204551    1873 prober.go:107] \"Probe succeeded\" probeType=\"Readiness\" pod=\"kube-system/coredns-5d78c9869d-q2xlm\""
                2 -> "E1208 $time.310922    1873 kubelet_node_status.go:549] \"Error updating node status, will retry\" err=\"Unauthorized\""
                else -> "I1208 $time.415870    1873 kubelet.go:2448] \"SyncLoop UPDATE\" source=\"api\" pods=[\"monitoring/node-exporter-ws4tq\"]"
            }
            "etcd" -> "{\"level\":\"info\",\"ts\":\"2026-12-08T$time.118Z\",\"caller\":\"mvcc/index.go:214\",\"msg\":\"compact tree index\",\"revision\":${1_204_000 + index}}"
            "containerd", "cri" -> "time=\"2026-12-08T$time.118Z\" level=info msg=\"ImageCreate event name:\\\"registry.k8s.io/pause:3.10\\\"\""
            else -> "2026/12/08 $time $id: [talos] service[$id](Running): Health check successful"
        }
    }

    /** Kernel messages as `talosctl dmesg` prints them, one with a continuation line. */
    fun kernelLog(): List<String> = listOf(
        "kern:  notice: [2026-12-08T09:13:41.000000000Z]: Linux version 6.18.2-talos (root@buildkitsandbox) #1 SMP",
        "kern:    info: [2026-12-08T09:13:41.004214000Z]: Command line: talos.platform=metal console=ttyS0",
        "kern:    info: [2026-12-08T09:13:43.118021000Z]: virtio_net virtio1 eth0: renamed from enp0s3",
        "kern:    info: [2026-12-08T09:13:43.540871000Z]: EXT4-fs (sda6): mounted filesystem with ordered data mode",
        "kern:    warn: [2026-12-08T09:13:44.902113000Z]: xfs filesystem being mounted at /var supports timestamps until 2038",
        "kern:    info: [2026-12-08T09:13:49.054653768Z]: usb 1-1: new high-speed USB device number 2 using xhci_hcd",
        " SUBSYSTEM=usb",
        " DEVICE=c189:1",
        "kern:     err: [2026-12-08T09:14:02.310922000Z]: nvme nvme0: I/O 412 QID 3 timeout, aborting",
    )

    private const val GIB = 1024.0 * 1024.0 * 1024.0
}
