package io.github.johnnycube.poctos.data.talos

import dev.talos.api.common.NetIP
import dev.talos.api.common.NetIPPrefix
import dev.talos.api.resource.definitions.block.DiskSpec
import dev.talos.api.resource.definitions.block.MountRequestSpec
import dev.talos.api.resource.definitions.enums.BlockEncryptionProviderType
import dev.talos.api.resource.definitions.enums.BlockFilesystemType
import dev.talos.api.resource.definitions.enums.NethelpersFamily
import dev.talos.api.resource.definitions.enums.NethelpersLinkType
import dev.talos.api.resource.definitions.enums.NethelpersOperationalState
import dev.talos.api.resource.definitions.enums.NethelpersScope
import dev.talos.api.resource.definitions.network.AddressStatusSpec
import dev.talos.api.resource.definitions.network.LinkStatusSpec
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.AddressScope
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.HardwareType
import io.github.johnnycube.poctos.domain.model.LinkState
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import dev.talos.api.resource.definitions.block.MountStatusSpec as BlockMountStatusSpec

/** Disks, links, addresses and mounts through the gateway against a fake apid that keeps resources. */
class TalosResourcesTest {
    private val pki = TestPki()
    private val apid = FakeApid(pki)
    private val factory =
        TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window), callTimeout = 5.seconds)

    @AfterTest
    fun stop() = apid.close()

    private suspend fun session(): ManagedClusterSession {
        val (keys, certificate) = pki.client("os:reader")
        val identity = VaultSecret.TalosIdentity(TestPki.pem(certificate), SecretValue(TestPki.goEd25519KeyPem(keys)))
        val cluster = Fixtures.cluster(endpoints = listOf(apid.endpoint)).copy(caPem = TestPki.pem(pki.ca))
        return (factory.create(cluster) { Outcome.Success(identity) } as Outcome.Success).value
    }

    private inline fun <T> ManagedClusterSession.use(block: (ManagedClusterSession) -> T): T = try {
        block(this)
    } finally {
        close()
    }

    private val disks = listOf(
        FakeApid.cosiResource(
            "runtime",
            "Disks.block.talos.dev",
            "sda",
            DiskSpec(size = 512_110_190_592, model = "Samsung SSD 870", serial = "S6PN", transport = "sata", dev_path = "/dev/sda"),
        ),
        FakeApid.cosiResource(
            "runtime",
            "Disks.block.talos.dev",
            "sr0",
            DiskSpec(size = 1, transport = "sata", dev_path = "/dev/sr0", readonly = true, rotational = true, cdrom = true),
        ),
    )

    @Test
    fun disksComeWithSizeTransportModelAndSerial() = runBlocking<Unit> {
        apid.cosi(disks)
        val answer = session().use { it.disks("10.5.0.2") }
        assertEquals(
            listOf(
                Disk(
                    "sda", "/dev/sda", 512_110_190_592, "Samsung SSD 870", "S6PN", "sata",
                    readOnly = false, rotational = false, cdrom = false,
                ),
                Disk("sr0", "/dev/sr0", 1, "", "", "sata", readOnly = true, rotational = true, cdrom = true),
            ),
            answer.getOrNull(),
        )
        assertEquals("10.5.0.2", apid.requests.single().headers["node"])
    }

    @Test
    fun linksSayTheirKindStateHardwareAddressAndMtu() = runBlocking<Unit> {
        apid.cosi(
            listOf(
                FakeApid.cosiResource(
                    "network",
                    "LinkStatuses.net.talos.dev",
                    "eth0",
                    LinkStatusSpec(
                        index = 2,
                        type = NethelpersLinkType.LINK_ETHER,
                        hardware_addr = byteArrayOf(0x52, 0x54, 0x00, 0x4a, 0x10, 0x21).toByteString(),
                        mtu = 1500,
                        operational_state = NethelpersOperationalState.OPER_STATE_UP,
                        link_state = true,
                        speed_megabits = 1000,
                    ),
                ),
                FakeApid.cosiResource(
                    "network",
                    "LinkStatuses.net.talos.dev",
                    "tunl0",
                    LinkStatusSpec(
                        index = 4,
                        type = NethelpersLinkType.LINK_TUNNEL,
                        kind = "ipip",
                        mtu = 1480,
                        operational_state = NethelpersOperationalState.OPER_STATE_DOWN,
                    ),
                ),
            ),
        )
        val links = session().use { it.networkLinks(null) }.getOrNull()!!
        assertEquals(
            listOf(
                NetworkLink("eth0", 1, "", "52:54:00:4a:10:21", 1500, LinkState.UP, carrier = true, speedMegabits = 1000),
                NetworkLink("tunl0", 768, "ipip", "", 1480, LinkState.DOWN, carrier = false, speedMegabits = null),
            ),
            links,
        )
        assertEquals(listOf(HardwareType.ETHERNET, HardwareType.IPIP_TUNNEL), links.map { it.hardware })
    }

    @Test
    fun addressesSayTheirLink() = runBlocking<Unit> {
        apid.cosi(
            listOf(
                FakeApid.cosiResource(
                    "network",
                    "AddressStatuses.net.talos.dev",
                    "eth0/10.5.0.2/24",
                    AddressStatusSpec(
                        address = NetIPPrefix(byteArrayOf(10, 5, 0, 2).toByteString(), 24),
                        local = NetIP(byteArrayOf(10, 5, 0, 2).toByteString()),
                        link_index = 2,
                        link_name = "eth0",
                        family = NethelpersFamily.FAMILY_INET4,
                        scope = NethelpersScope.SCOPE_GLOBAL,
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(NetworkAddress("10.5.0.2/24", "eth0", AddressScope.GLOBAL)),
            session().use { it.networkAddresses(null) }.getOrNull(),
        )
    }

    @Test
    fun mountsSayTheirSourceTargetAndFilesystem() = runBlocking<Unit> {
        apid.cosi(
            listOf(
                FakeApid.cosiResource(
                    "runtime",
                    "MountStatuses.block.talos.dev",
                    "EPHEMERAL",
                    BlockMountStatusSpec(
                        spec = MountRequestSpec(volume_id = "EPHEMERAL"),
                        target = "/var",
                        source = "/dev/sda6",
                        filesystem = BlockFilesystemType.FILESYSTEM_TYPE_XFS,
                        encryption_provider = BlockEncryptionProviderType.ENCRYPTION_PROVIDER_LUKS2,
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(Mount("EPHEMERAL", "/dev/sda6", "/var", "xfs", "EPHEMERAL", readOnly = false, encrypted = true)),
            session().use { it.mounts(null) }.getOrNull(),
        )
    }

    /**
     * The filesystem types Talos 1.15 adds, nfs (8) and tmpfs (9), by their names. The protocol files of talos-kmp do
     * not have them, so the field (number 4, a varint) is written here as the node sends it.
     */
    @Test
    fun theFilesystemsNewInTalos115HaveTheirNames() = runBlocking<Unit> {
        fun mount(id: String, filesystem: Byte) = FakeApid.cosiResource(
            "runtime",
            "MountStatuses.block.talos.dev",
            id,
            BlockMountStatusSpec(target = "/var/mnt/$id").encode() + byteArrayOf((4 shl 3).toByte(), filesystem),
        )
        apid.cosi(listOf(mount("cache", 9), mount("share", 8)))
        assertEquals(
            listOf("/var/mnt/cache" to "tmpfs", "/var/mnt/share" to "nfs"),
            session().use { it.mounts(null) }.getOrNull()?.map { it.target to it.filesystem },
        )
    }

    /** A Talos without the type: a calm failure of its own, told apart from a refusal by the node's definitions. */
    @Test
    fun aTypeTheNodeDoesNotHaveIsUnknownNotRefused() = runBlocking<Unit> {
        apid.cosi(disks)
        assertEquals(
            Outcome.Failure(TalosFailure.UnknownResourceType("MountStatuses.block.talos.dev")),
            session().use { it.mounts(null) },
        )
    }

    @Test
    fun aTypeTheRoleMayNotReadIsRefused() = runBlocking<Unit> {
        apid.cosi(disks, refused = setOf("Disks.block.talos.dev"))
        val answer = session().use { it.disks(null) }
        assertIs<TalosFailure.PermissionDenied>(answer.failureOrNull())
    }

    /** A machine in a container has no disks: an empty list, not a failure. */
    @Test
    fun aNodeWithoutDisksAnswersAnEmptyList() = runBlocking<Unit> {
        apid.cosi(disks.map { it.copy(metadata = it.metadata?.copy(namespace = "elsewhere")) })
        assertEquals(Outcome.Success(emptyList()), session().use { it.disks(null) })
    }
}
