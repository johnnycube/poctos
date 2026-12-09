package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where a ticket's write may go (M4-5 step A2, Q13): endpoints compared structurally, and the cluster's CA. */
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
        // As the import and the gateway read them (talos-kmp's TalosEndpoint.parse; A2 review M1).
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("https://cp-1.lab/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("cp-1.lab:50000/"))
        assertEquals("cp-1.lab:50000", ConfirmedServer.normalised("https://cp-1.lab:50000//"))
        assertEquals("[fd00::1]:50000", ConfirmedServer.normalised("https://[fd00::1]/"))
        assertEquals("[fd00::1]:50001", ConfirmedServer.normalised("[fd00::1]50001"))
        assertTrue(server("https://cp-1.lab/", "cp-2.lab:50000/").admits(listOf("cp-1.lab", "https://cp-2.lab"), ca))
        assertTrue(server("cp-1.lab", "10.0.0.2:50000").admits(listOf("CP-1.lab:50000", "10.0.0.2"), ca))
        assertTrue(server("[fd00::1]").admits(listOf("fd00::1"), CaFingerprint("AB".repeat(32))))
    }

    @Test
    fun anotherEndpointPortOrCaIsAnotherCluster() {
        val confirmed = server("cp-1.lab", "cp-2.lab")
        assertFalse(confirmed.admits(listOf("cp-3.lab"), ca))
        assertFalse(confirmed.admits(listOf("cp-1.lab", "cp-3.lab"), ca), "every endpoint the client may try")
        assertFalse(confirmed.admits(listOf("cp-1.lab:50001"), ca))
        assertFalse(confirmed.admits(emptyList(), ca))
        assertFalse(confirmed.admits(listOf("cp-1.lab"), CaFingerprint("cd".repeat(32))))
    }

    @Test
    fun whatIsNoEndpointAdmitsNothing() {
        listOf(
            "", " ", "https://", "/", "cp-1.lab:port", "cp-1.lab:70000", "cp-1.lab:0", "[fd00::1", "[fd00::1]x", "[]", "[]:50000",
            "user@cp-1.lab", ":50000", "cp-1.lab/v1", "cp-1.lab?x", "cp-1.lab#x", "http://cp-1.lab", "HTTPS://cp-1.lab", "cp 1.lab",
        ).forEach { assertNull(ConfirmedServer.normalised(it), it) }
        assertFalse(server("cp-1.lab", "cp-2.lab/v1").admits(listOf("cp-1.lab"), ca), "a stored endpoint that does not read")
        assertFalse(ConfirmedServer.NOWHERE.admits(listOf("cp-1.lab"), ca))
    }
}
