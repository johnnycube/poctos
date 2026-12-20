package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Where a ticket's write may go: the endpoint of one attempt, compared structurally with the
 * confirmed cluster's; and which registrations are the same server.
 */
class ConfirmedServerTest {
    private val ca = CaFingerprint("ab".repeat(32))

    private fun server(vararg endpoints: String) = ConfirmedServer.of(
        Fixtures.cluster(endpoints = endpoints.toList()).copy(caFingerprint = ca),
    )

    @Test
    fun theSameEndpointWrittenDifferentlyIsTheSame() {
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised(" CP-1.Lab "))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("cp-1.lab:50000"))
        assertEquals("[fd00::1]:50000", ConfirmedServer.normalised("fd00::1"))
        assertEquals("[fd00::1]:50000", ConfirmedServer.normalised("[FD00::1]"))
        assertEquals("[fd00::1]:6443", ConfirmedServer.normalised("[fd00::1]:6443"))
        // As the import and the gateway read them (talos-kmp's TalosEndpoint.parse): a URL without a port is
        // dialled at 443 since talos-kmp 0.4.0, as talosctl dials it.
        assertEquals("cp-1.lab:443", ConfirmedServer.normalised("https://cp-1.lab/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("cp-1.lab:50000/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("https://cp-1.lab:50000//"))
        assertEquals("[fd00::1]:443", ConfirmedServer.normalised("https://[fd00::1]/"))
        assertEquals("[fd00::1]:443", ConfirmedServer.normalised("https://fd00::1"))
        assertTrue(server("https://cp-1.lab/", "cp-2.lab:50000/").admits("cp-1.lab:443"))
        assertFalse(server("https://cp-1.lab/", "cp-2.lab:50000/").admits("cp-1.lab:50000"), "a URL without a port is not apid's port")
        assertTrue(server("https://cp-1.lab/", "cp-2.lab:50000/").admits("cp-2.lab:50000"))
        assertTrue(server("cp-1.lab", "10.0.0.2:50000").admits("CP-1.lab:50000"))
        assertTrue(server("cp-1.lab", "10.0.0.2:50000").admits("10.0.0.2:50000"))
        assertTrue(server("[fd00::1]").admits("[fd00::1]:50000"))
    }

    @Test
    fun anotherEndpointOrPortIsAnotherCluster() {
        val confirmed = server("cp-1.lab", "cp-2.lab")
        assertFalse(confirmed.admits("cp-3.lab:50000"))
        assertFalse(confirmed.admits("cp-1.lab:50001"))
        assertFalse(confirmed.admits(""))
        assertFalse(confirmed.admits("cp-1.lab.evil:50000"))
    }

    @Test
    fun whatIsNoEndpointAdmitsNothing() {
        listOf(
            "", " ", "https://", "/", "cp-1.lab:port", "cp-1.lab:70000", "cp-1.lab:0", "[fd00::1", "[fd00::1]x", "[]", "[]:50000",
            "user@cp-1.lab", ":50000", "cp-1.lab/v1", "cp-1.lab?x", "cp-1.lab#x", "http://cp-1.lab", "HTTPS://cp-1.lab", "cp 1.lab",
            "[fd00::1]50001", "cp-1.lab:+443", "xn--127-.0.0.1", "xn--evil-.example", "xn--c.lab", "cp-1.lab\\good.example", "10.0.0.1%32",
        ).forEach { assertNull(ConfirmedServer.normalised(it), it) }
        assertFalse(ConfirmedServer.NOWHERE.admits("cp-1.lab:50000"))
    }

    /** The client never dials an endpoint that does not read, so the fence admits the others and never that one. */
    @Test
    fun aStoredEndpointThatIsNoAddressAdmitsNothingAndTheOthersStay() {
        for (confirmed in listOf(server("cp-1.lab", "10.1", "cp..lab"), server("10.1", "cp..lab", "cp-1.lab"))) {
            assertTrue(confirmed.admits("cp-1.lab:50000"))
            listOf("10.1:50000", "10.0.0.1:50000", "cp..lab:50000", "cp-2.lab:50000").forEach { assertFalse(confirmed.admits(it), it) }
        }
        val none = server("10.1", "cp..lab")
        listOf("10.1:50000", "10.0.0.1:50000", "cp..lab:50000", "").forEach { assertFalse(none.admits(it), it) }
    }

    /** Erring strict: the same text for a host means one server, also where poctos dials neither. */
    @Test
    fun registrationsThatShareAnUnusableEndpointAreOneServer() {
        fun other(id: String, vararg endpoints: String) =
            Fixtures.cluster(id = id, endpoints = endpoints.toList()).copy(caFingerprint = CaFingerprint(id.repeat(32)))
        val old = other("01", "xn--Evil-.lab", "cp-1.lab")
        for (same in listOf("xn--evil-.lab", "https://XN--evil-.lab:50001/", "xn--evil-.lab.", "cp-1.lab")) {
            assertTrue(ConfirmedServer.sameServer(old, other("02", "10.0.0.5", same)), same)
            assertTrue(ConfirmedServer.sameServer(other("02", same), old), same)
        }
        assertFalse(ConfirmedServer.sameServer(old, other("03", "evil.lab", "10.1", "")))
        assertFalse(ConfirmedServer.sameServer(other("04", "", "https://"), other("05", "/", " ")), "no host is no shared one")
    }

    /**
     * Registrations of one server share the CA or an endpoint's host; either is enough, and neither makes it another
     * server. The host counts without its port (erring strict): `https://cp-2.lab` (443) and `cp-2.lab` (50000)
     * still pair even when their CA bundles differ, such as the same CAs in another order.
     */
    @Test
    fun registrationsOfTheSameServerShareTheCaOrAnEndpointsHost() {
        val lab = Fixtures.cluster(id = "lab", endpoints = listOf("cp-1.lab", "cp-2.lab")).copy(caFingerprint = ca)
        val sameCa = Fixtures.cluster(id = "lab-vip", endpoints = listOf("10.0.0.5")).copy(caFingerprint = CaFingerprint("AB".repeat(32)))
        val sameEndpoint = Fixtures.cluster(
            id = "lab-old",
            endpoints = listOf("https://CP-2.lab:50000/"),
        ).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
        // The same host at https's port, as a URL without a port is dialled: another address, but the same host.
        val otherPort = Fixtures.cluster(
            id = "lab-443",
            endpoints = listOf("https://cp-2.lab/"),
        ).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
        val atAnotherPort = Fixtures.cluster(
            id = "lab-50001",
            endpoints = listOf("CP-1.LAB.:50001"),
        ).copy(caFingerprint = CaFingerprint("01".repeat(32)))
        val other = Fixtures.cluster(
            id = "garage",
            endpoints = listOf("cp-1.garage", "cp-3.lab:50000"),
        ).copy(caFingerprint = CaFingerprint("ef".repeat(32)))
        assertTrue(ConfirmedServer.sameServer(lab, lab))
        assertTrue(ConfirmedServer.sameServer(lab, sameCa))
        assertTrue(ConfirmedServer.sameServer(lab, sameEndpoint))
        assertTrue(ConfirmedServer.sameServer(sameEndpoint, lab))
        assertTrue(ConfirmedServer.sameServer(lab, otherPort), "https://cp-2.lab/ is cp-2.lab at 443")
        assertTrue(ConfirmedServer.sameServer(otherPort, lab))
        assertFalse(ConfirmedServer.sameServer(lab, other))
        assertFalse(ConfirmedServer.sameServer(other, sameCa))
        assertFalse(ConfirmedServer.sameServer(atAnotherPort, other))
        // The same host at another port, in capitals and with the root's dot: the same name.
        assertTrue(ConfirmedServer.sameServer(lab, atAnotherPort))
    }

    /** IPv6 hosts compare by their address as written in brackets or not, and ports are ignored there too. */
    @Test
    fun anIpv6HostPairsAtAnyPort() {
        val v6 = Fixtures.cluster(id = "v6", endpoints = listOf("[FD00::11]:50000")).copy(caFingerprint = ca)
        val url = Fixtures.cluster(
            id = "v6-url",
            endpoints = listOf("https://[fd00::11]/"),
        ).copy(caFingerprint = CaFingerprint("01".repeat(32)))
        val bare = Fixtures.cluster(id = "v6-bare", endpoints = listOf("fd00::11")).copy(caFingerprint = CaFingerprint("02".repeat(32)))
        val another = Fixtures.cluster(
            id = "v6-other",
            endpoints = listOf("[fd00::12]:50000"),
        ).copy(caFingerprint = CaFingerprint("03".repeat(32)))
        assertTrue(ConfirmedServer.sameServer(v6, url))
        assertTrue(ConfirmedServer.sameServer(url, bare))
        assertFalse(ConfirmedServer.sameServer(v6, another))
    }
}
