package io.github.johnnycube.poctos.domain.model

import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NodeNameTest {
    @Test
    fun anAddressAndAnAsciiNameCanBeAsked() {
        listOf("10.0.0.2", "fd00::1", "fe80::1%eth0", "talos-cp-1.lan").forEach { assertTrue(NodeName.isAskable(it), it) }
        listOf("", " ", "a b", "knöten", "10.0.0.2,10.0.0.3", "a\n", "a\u0000").forEach { assertFalse(NodeName.isAskable(it), it) }
    }

    /** Discovery may list an address that cannot be named before one that can. */
    @Test
    fun aMachineIsAskedByItsFirstUsableAddressElseByItsHostname() {
        val member = Fixtures.member("talos-cp-1", "10.0.0.2")
        assertEquals("10.0.0.2", member.copy(addresses = listOf("", "a,b", "10.0.0.2")).node)
        assertEquals("talos-cp-1", member.copy(addresses = listOf("a,b")).node)
        assertEquals("", member.copy(hostname = "", addresses = emptyList()).node)
    }
}
