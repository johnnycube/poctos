package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.AddressScope
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.LoadAverage
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.model.MemoryUsage
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.TalosVersion

/**
 * The six machines of the demo cluster and what never changes about them. All of it is made up: the addresses are those that RFC 5737
 * and RFC 3849 keep for documentation, the MAC addresses those of RFC 7042, and the disks are of no vendor.
 */
internal enum class DemoMachine(
    val controlPlane: Boolean,
    val number: Int,
    val release: String,
    val memory: MemoryUsage,
    val load: LoadAverage,
) {
    CP_1(controlPlane = true, 1, CURRENT, gib(total = 8.0, available = 4.7), LoadAverage(0.61, 0.55, 0.48)),
    CP_2(controlPlane = true, 2, CURRENT, gib(total = 8.0, available = 5.1), LoadAverage(0.44, 0.47, 0.41)),
    CP_3(controlPlane = true, 3, CURRENT, gib(total = 8.0, available = 5.3), LoadAverage(0.38, 0.35, 0.36)),
    WORKER_1(controlPlane = false, 1, CURRENT, gib(total = 16.0, available = 9.2), LoadAverage(1.12, 0.96, 0.88)),
    WORKER_2(controlPlane = false, 2, CURRENT, gib(total = 16.0, available = 7.8), LoadAverage(1.47, 1.31, 1.18)),

    /** The machine in trouble, until it was restarted ([DemoMachines.inTrouble]). It also runs an older patch release. */
    WORKER_3(controlPlane = false, 3, OLDER, gib(total = 16.0, available = 1.1), LoadAverage(3.85, 3.40, 2.90)),
    ;

    val hostname: String = if (controlPlane) "demo-cp-$number" else "demo-worker-$number"

    /** The last part of every address of the machine. */
    private val host: Int = (if (controlPlane) 10 else 20) + number
    val address: String = "192.0.2.$host"
    val address6: String = "2001:db8::$host"

    val type: MachineType = if (controlPlane) MachineType.CONTROL_PLANE else MachineType.WORKER
    val member: ClusterMember = ClusterMember(hostname, hostname, type, listOf(address, address6), "Talos ($release)")
    val version: TalosVersion = TalosVersion(release, "demo", "linux", "amd64", "metal")

    /** Meaningful on a control plane machine only. */
    val etcdId: ULong = ETCD_IDS + number.toUInt()

    val disks: List<Disk> = listOf(
        disk(1, "nvme0n1", 1_000_204_886_016, "nvme"),
        disk(2, "sda", 500_107_862_016, "sata"),
    )

    private fun disk(index: Int, id: String, size: Long, transport: String) = Disk(
        id = id,
        devPath = "/dev/$id",
        sizeBytes = size,
        model = "Demo Disk $index",
        serial = "DEMO-${(host * 10 + index).toString().padStart(4, '0')}",
        transport = transport,
        readOnly = false,
        rotational = false,
        cdrom = false,
    )

    val links: List<NetworkLink> = listOf(
        NetworkLink("cni0", ETHERNET, "bridge", mac('a'), 1450, LinkState.UP, carrier = true, speedMegabits = null),
        NetworkLink("eth0", ETHERNET, "", mac('0'), 1500, LinkState.UP, carrier = true, speedMegabits = 1000),
        NetworkLink("eth1", ETHERNET, "", mac('b'), 1500, LinkState.DOWN, carrier = false, speedMegabits = null),
        NetworkLink("lo", LOOPBACK, "", "", 65536, LinkState.UNKNOWN, carrier = true, speedMegabits = null),
    )

    /** [kind] keeps the links of one machine apart, the machine's own digit the machines. */
    private fun mac(kind: Char): String = "00:00:5e:00:53:$kind${ordinal + 1}"

    val addresses: List<NetworkAddress> = listOf(
        NetworkAddress("198.51.100.${ordinal * 16 + 1}/28", "cni0", AddressScope.GLOBAL),
        NetworkAddress("$address/24", "eth0", AddressScope.GLOBAL),
        NetworkAddress("$address6/64", "eth0", AddressScope.GLOBAL),
        NetworkAddress("fe80::200:5eff:fe00:530${ordinal + 1}/64", "eth0", AddressScope.LINK),
        NetworkAddress("127.0.0.1/8", "lo", AddressScope.HOST),
        NetworkAddress("::1/128", "lo", AddressScope.HOST),
    )

    val mounts: List<Mount> = listOf(
        volume("EPHEMERAL", "/dev/nvme0n1p6", "/var", encrypted = false),
        volume("STATE", "/dev/nvme0n1p5", "/system/state", encrypted = true),
        directory("/var/lib"),
        directory("/var/lib/kubelet"),
        directory("/var/log"),
    )

    private fun volume(id: String, source: String, target: String, encrypted: Boolean) =
        Mount(id, source, target, "xfs", id, readOnly = false, encrypted = encrypted)

    private fun directory(path: String) = Mount(path, "", path, "none", path, readOnly = false, encrypted = false)

    /** The ids of the services `talosctl services` would list. */
    val services: List<String> = COMMON_SERVICES.let { if (controlPlane) (it + ETCD_SERVICE).sorted() else it }

    companion object {
        const val ETCD = ETCD_SERVICE
        const val KUBELET = KUBELET_SERVICE

        val controlPlanes: List<DemoMachine> = entries.filter { it.controlPlane }

        /** The machines behind the cluster's two endpoints, in their order. */
        val endpoints: List<DemoMachine> = listOf(CP_1, CP_2)

        val etcdMembers: List<EtcdMember> = controlPlanes.map {
            EtcdMember(
                it.etcdId,
                it.hostname,
                isLearner = false,
                peerUrls = listOf("https://${it.address}:2380"),
                clientUrls = listOf("https://${it.address}:2379"),
            )
        }

        /** The machine that [node] names, by an address or its hostname as `talosctl --nodes` does. */
        fun named(node: String): DemoMachine? = entries.firstOrNull { node == it.address || node == it.address6 || node == it.hostname }
    }
}

private const val CURRENT = "v1.14.7"
private const val OLDER = "v1.14.6"

// What the machines are made from stands out here: an enum's companion is not there yet while its entries are built.
private const val ETCD_SERVICE = "etcd"
private const val KUBELET_SERVICE = "kubelet"
private const val ETCD_IDS: ULong = 0xDE30_0000u
private const val ETHERNET = 1
private const val LOOPBACK = 772
private val COMMON_SERVICES = listOf("apid", "containerd", "cri", KUBELET_SERVICE, "machined", "syslogd", "trustd", "udevd")
private const val GIB = 1024.0 * 1024.0 * 1024.0

private fun gib(total: Double, available: Double) = MemoryUsage(
    totalBytes = (total * GIB).toLong(),
    availableBytes = (available * GIB).toLong(),
    freeBytes = (available * GIB / 2).toLong(),
)
