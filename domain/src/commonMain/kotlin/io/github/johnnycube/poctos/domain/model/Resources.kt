package io.github.johnnycube.poctos.domain.model

// The resources a machine keeps as `talosctl get` shows them (since 0.4): disks, network links and addresses, mounts.
// Mirrors of talos-kmp's models without depending on the library; every text is what the node sent, untrusted.

/** A disk of a node (`talosctl get disks`). A node in a container has none. */
data class Disk(
    /** The kernel's name: `sda`, `nvme0n1`. */
    val id: String,
    /** `/dev/sda`. */
    val devPath: String,
    val sizeBytes: Long,
    /** Empty when the disk reports none, as are [serial] and [transport]. */
    val model: String,
    val serial: String,
    /** How the disk is attached: `sata`, `nvme`, `virtio`, `usb`. */
    val transport: String,
    val readOnly: Boolean,
    val rotational: Boolean,
    val cdrom: Boolean,
)

/** The operational state of a link (RFC 2863), as the kernel reports it. */
enum class LinkState { UP, DOWN, LOWER_LAYER_DOWN, DORMANT, TESTING, NOT_PRESENT, UNKNOWN }

/**
 * The kind of hardware header of a link, from the kernel's `ARPHRD_*` number (`talosctl get links`, column "Type").
 * Named are the ones a Talos node shows: Ethernet for physical, bond, bridge, VLAN and VXLAN links; loopback; none
 * for WireGuard and tun links; and the tunnels the kernel creates for its tunnel modules on every Talos node (`tunl0`,
 * `ip6tnl0`, `sit0`, `gre0`, `ip6gre0`). Anything else is [OTHER], shown with its number.
 */
enum class HardwareType {
    ETHERNET,
    LOOPBACK,

    /** No hardware header: WireGuard, tun. */
    NONE,

    /** IP in IP, `tunl0`, and IPsec's VTI. */
    IPIP_TUNNEL,

    /** IPv6 in IPv6, `ip6tnl0`. */
    IP6_TUNNEL,

    /** IPv6 in IPv4, `sit0`. */
    SIT_TUNNEL,

    /** GRE over IPv4, `gre0`. */
    GRE_TUNNEL,

    /** GRE over IPv6, `ip6gre0`. */
    GRE6_TUNNEL,
    INFINIBAND,
    OTHER,
    ;

    companion object {
        /** The type of the kernel's `ARPHRD_*` [number] (`include/uapi/linux/if_arp.h`). */
        fun of(number: Int): HardwareType = when (number) {
            1 -> ETHERNET
            32 -> INFINIBAND
            768 -> IPIP_TUNNEL
            769 -> IP6_TUNNEL
            772 -> LOOPBACK
            776 -> SIT_TUNNEL
            778 -> GRE_TUNNEL
            823 -> GRE6_TUNNEL
            65534 -> NONE
            else -> OTHER
        }
    }
}

/** A network link of a node (`talosctl get links`). */
data class NetworkLink(
    /** The link's name: `eth0`, `lo`, `bond0`. */
    val id: String,
    /** The kernel's `ARPHRD_*` number; [hardware] names it. */
    val hardwareType: Int,
    /** The kind of a virtual link: `bond`, `vlan`, `veth`, `wireguard`; empty for a physical one. */
    val kind: String,
    /** Colon-separated hex; empty when there is none. */
    val hardwareAddress: String,
    val mtu: Int,
    val state: LinkState,
    /** Whether the link has a carrier. */
    val carrier: Boolean,
    /** Null when the driver reports none. */
    val speedMegabits: Long?,
) {
    val hardware: HardwareType get() = HardwareType.of(hardwareType)

    /** A port with a cable or a card behind it: Ethernet or InfiniBand hardware and no virtual kind. */
    val isPhysical: Boolean
        get() = kind.isBlank() && (hardware == HardwareType.ETHERNET || hardware == HardwareType.INFINIBAND)
}

/** Where an address is valid, as the kernel scopes it. */
enum class AddressScope { GLOBAL, SITE, LINK, HOST, NOWHERE, UNKNOWN }

/** An address of a node (`talosctl get addresses`). */
data class NetworkAddress(
    /** With its prefix length: `10.5.0.2/24`, `fd00::2/64`. */
    val address: String,
    /** The [NetworkLink.id] of the link it is on. */
    val linkName: String,
    val scope: AddressScope,
)

/**
 * A mount of a node (`talosctl get mountstatus`): the volumes Talos mounts and the directories it binds into them, not
 * every mount of the kernel.
 */
data class Mount(
    /** The volume, `EPHEMERAL`, or the directory Talos binds, `/var/lib/kubelet`. */
    val id: String,
    /** The device or directory mounted; empty for every mount of a node in a container. */
    val source: String,
    val target: String,
    /** As `talosctl` names it: `xfs`, `ext4`, `vfat`, `none` for a directory bound within a volume. */
    val filesystem: String,
    /** The volume the mount belongs to. */
    val volumeId: String,
    val readOnly: Boolean,
    val encrypted: Boolean,
)

/** The network of a node: two calls, each with its own outcome, so a refused one never hides the other. */
data class NetworkDetail(val links: Outcome<List<NetworkLink>>, val addresses: Outcome<List<NetworkAddress>>)
