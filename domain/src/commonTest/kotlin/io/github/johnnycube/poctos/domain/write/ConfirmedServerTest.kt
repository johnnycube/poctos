package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Where a ticket's write may go (M4-5 steps A2 and A3, Q13): the endpoint of one attempt, compared structurally with the
 * confirmed cluster's; and which registrations are the same server (Q96).
 */
class ConfirmedServerTest {
    private val ca = CaFingerprint("ab".repeat(32))

    private fun server(vararg endpoints: String) = ConfirmedServer.of(Fixtures.cluster(endpoints = endpoints.toList()).copy(caFingerprint = ca))

    @Test
    fun theSameEndpointWrittenDifferentlyIsTheSame() {
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised(" CP-1.Lab "))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("cp-1.lab:50000"))
        assertEquals("[fd00::1]:50000", ConfirmedServer.normalised("fd00::1"))
        assertEquals("[fd00::1]:50000", ConfirmedServer.normalised("[FD00::1]"))
        assertEquals("[fd00::1]:6443", ConfirmedServer.normalised("[fd00::1]:6443"))
        // As the import and the gateway read them (talos-kmp's TalosEndpoint.parse; A2 review M1): a URL without a port is
        // dialled at 443 since talos-kmp 0.4.0 (Q145), as talosctl dials it.
        assertEquals("cp-1.lab:443", ConfirmedServer.normalised("https://cp-1.lab/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("cp-1.lab:50000/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("https://cp-1.lab:50000//"))
        assertEquals("[fd00::1]:443", ConfirmedServer.normalised("https://[fd00::1]/"))
        assertEquals("[fd00::1]:443", ConfirmedServer.normalised("https://fd00::1"))
        assertEquals("[fd00::1]:50001", ConfirmedServer.normalised("[fd00::1]50001"))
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
        ).forEach { assertNull(ConfirmedServer.normalised(it), it) }
        assertFalse(server("cp-1.lab", "cp-2.lab/v1").admits("cp-1.lab:50000"), "a stored endpoint that does not read")
        assertFalse(ConfirmedServer.NOWHERE.admits("cp-1.lab:50000"))
    }

    /** Q96: registrations of one server share the CA or an endpoint; either is enough, and neither makes it another server. */
    @Test
    fun registrationsOfTheSameServerShareTheCaOrAnEndpoint() {
        val lab = Fixtures.cluster(id = "lab", endpoints = listOf("cp-1.lab", "cp-2.lab")).copy(caFingerprint = ca)
        val sameCa = Fixtures.cluster(id = "lab-vip", endpoints = listOf("10.0.0.5")).copy(caFingerprint = CaFingerprint("AB".repeat(32)))
        val sameEndpoint = Fixtures.cluster(id = "lab-old", endpoints = listOf("https://CP-2.lab:50000/")).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
        // The same host at https's port, as a URL without a port is dialled: another address, so another server unless the CA says so.
        val otherPort = Fixtures.cluster(id = "lab-443", endpoints = listOf("https://cp-2.lab/")).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
        val atApidPort = Fixtures.cluster(id = "lab-50000", endpoints = listOf("https://cp-3.lab/", "cp-2.lab:443")).copy(caFingerprint = CaFingerprint("01".repeat(32)))
        val other = Fixtures.cluster(id = "edge", endpoints = listOf("cp-1.edge", "cp-1.lab:50001")).copy(caFingerprint = CaFingerprint("ef".repeat(32)))
        assertTrue(ConfirmedServer.sameServer(lab, lab))
        assertTrue(ConfirmedServer.sameServer(lab, sameCa))
        assertTrue(ConfirmedServer.sameServer(lab, sameEndpoint))
        assertTrue(ConfirmedServer.sameServer(sameEndpoint, lab))
        assertFalse(ConfirmedServer.sameServer(lab, other))
        assertFalse(ConfirmedServer.sameServer(other, sameCa))
        assertFalse(ConfirmedServer.sameServer(lab, otherPort))
        assertTrue(ConfirmedServer.sameServer(otherPort, atApidPort), "https://cp-2.lab/ and cp-2.lab:443 dial the same address")
    }
}
