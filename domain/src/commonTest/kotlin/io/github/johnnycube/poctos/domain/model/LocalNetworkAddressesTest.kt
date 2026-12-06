package io.github.johnnycube.poctos.domain.model

import io.github.johnnycube.poctos.domain.model.HostLocality.LOCAL
import io.github.johnnycube.poctos.domain.model.HostLocality.LOOPBACK
import io.github.johnnycube.poctos.domain.model.HostLocality.NAME
import io.github.johnnycube.poctos.domain.model.HostLocality.REMOTE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalNetworkAddressesTest {
    private fun assertLocality(expected: HostLocality, vararg hosts: String) {
        hosts.forEach { assertEquals(expected, LocalNetworkAddresses.classify(it), it) }
    }

    @Test
    fun rfc1918LinkLocalAndCgnatAreLocal() = assertLocality(
        LOCAL,
        "10.0.0.1", "10.0.2.2", "10.255.255.255",
        "172.16.0.1", "172.30.0.11", "172.31.255.255",
        "192.168.0.1", "192.168.10.100",
        "169.254.1.1",
        "100.64.0.1", "100.127.255.255",
    )

    @Test
    fun multicastAndBroadcastAreLocal() = assertLocality(LOCAL, "224.0.0.251", "239.255.255.250", "255.255.255.255", "ff02::fb")

    @Test
    fun theEdgesOfTheRangesArePublic() = assertLocality(
        REMOTE,
        "172.15.255.255", "172.32.0.1", "192.167.1.1", "192.169.0.1", "100.63.255.255", "100.128.0.1", "169.253.1.1",
        "11.0.0.1", "9.255.255.255",
    )

    @Test
    fun publicAddressesAreRemote() = assertLocality(REMOTE, "1.1.1.1", "8.8.8.8", "140.82.121.3", "2001:db8::1", "2a00:1450:4001:80b::200e")

    @Test
    fun loopbackAndThisHostAreNeverGated() = assertLocality(
        LOOPBACK,
        "127.0.0.1", "127.1.2.3", "0.0.0.0", "::1", "::", "[::1]", "localhost", "LOCALHOST", "app.localhost", "::ffff:127.0.0.1",
    )

    @Test
    fun ipv6LinkLocalAndUniqueLocalAreLocal() = assertLocality(
        LOCAL,
        "fe80::1", "fe80::1c2b:3cff:fe4d:5e6f", "febf::1", "[fe80::1]", "fe80::1%wlan0", "fe80::1%25eth0",
        "fc00::1", "fd12:3456:789a::10", "FD00::1",
    )

    @Test
    fun theNeighboursOfTheIpv6RangesAreRemote() = assertLocality(REMOTE, "fec0::1", "fe00::1", "fb00::1", "fe7f::1")

    @Test
    fun anIpv4MappedAddressIsTheAddressItCarries() {
        assertLocality(LOCAL, "::ffff:192.168.1.10", "::ffff:c0a8:010a")
        assertLocality(REMOTE, "::ffff:8.8.8.8")
    }

    @Test
    fun invalidNamesNeverResolveSoTheyAreNotLocal() = assertLocality(REMOTE, "prod-eu-1.demo.poctos.invalid", "invalid")

    @Test
    fun mdnsNamesAreLocal() = assertLocality(LOCAL, "k3s.local", "K3S.LOCAL.", "pi.lan.local")

    @Test
    fun otherNamesNeedTheResolver() = assertLocality(
        NAME,
        "k3s.home.arpa", "kube.example.com", "localdomain", "local.example.com", "nas", "10.1", "192.168.1", "010.0.0.1x", "256.1.1.1",
        "1.2.3.4.5",
    )

    @Test
    fun brokenIpv6IsAName() = assertLocality(NAME, "fe80:::1", "1:2:3:4:5:6:7:8:9", "fe80::1::2", "gggg::1")

    @Test
    fun resolvedAddressesAreLocalOnlyInTheRanges() {
        assertTrue(LocalNetworkAddresses.isLocalAddress("192.168.10.100"))
        assertTrue(LocalNetworkAddresses.isLocalAddress("fe80::1%wlan0"))
        assertFalse(LocalNetworkAddresses.isLocalAddress("127.0.0.1"))
        assertFalse(LocalNetworkAddresses.isLocalAddress("8.8.8.8"))
        assertFalse(LocalNetworkAddresses.isLocalAddress("k3s.local"))
    }

    @Test
    fun onlyTheUnansweredStatesBlock() {
        val blocking = LocalNetworkPermission.entries.filter { it.blocksLocalNetwork }
        assertEquals(
            listOf(LocalNetworkPermission.NOT_ASKED, LocalNetworkPermission.DENIED, LocalNetworkPermission.DENIED_PERMANENTLY),
            blocking,
        )
    }
}
