package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Where an endpoint is dialled: a URL without a port at 443, as `talosctl` and talos-kmp 0.4.0 dial it, anything
 * else at its port or apid's. data-talos's `EndpointAddressTest` holds the same forms to the library's parser.
 */
class EndpointAddressTest {
    private fun dialled(text: String): String? = EndpointAddress.parse(text)?.toString()

    @Test
    fun anEndpointWithoutTheSchemeIsDialledAtItsPortOrApids() {
        assertEquals("10.0.0.10:50000", dialled("10.0.0.10"))
        assertEquals("10.0.0.10:50001", dialled("10.0.0.10:50001"))
        assertEquals("CP-1.Lab:50000", dialled(" CP-1.Lab "), "the host's case is kept")
        assertEquals("[fd00::1]:50000", dialled("fd00::1"))
        assertEquals("[fd00::1]:50000", dialled("[fd00::1]"))
        assertEquals("[fd00::1]:6443", dialled("[fd00::1]:6443"))
        assertEquals("cp-1.lab:50000", dialled("cp-1.lab:50000//"))
        assertFalse(EndpointAddress.parse("cp-1.lab")!!.writtenAsUrl)
    }

    @Test
    fun aUrlIsDialledAtItsPortOrHttps() {
        assertEquals("cp-1.lab:443", dialled("https://cp-1.lab"))
        assertEquals("cp-1.lab:443", dialled("https://cp-1.lab/"))
        assertEquals("cp-1.lab:8443", dialled("https://cp-1.lab:8443/"))
        assertEquals("cp-1.lab:50000", dialled("https://cp-1.lab:50000"))
        assertEquals("[fd00::1]:443", dialled("https://[fd00::1]/"))
        assertEquals("[fd00::1]:443", dialled("https://fd00::1"))
        assertEquals("[::1]:50000", dialled("https://[::1]:50000"))
        assertTrue(EndpointAddress.parse("https://cp-1.lab")!!.writtenAsUrl)
        assertTrue(EndpointAddress.parse("https://cp-1.lab:50000")!!.writtenAsUrl)
    }

    @Test
    fun theAddressNotTheSpellingMakesTwoEqual() {
        assertEquals(EndpointAddress.parse("https://cp-1.lab:50000"), EndpointAddress.parse("cp-1.lab"))
        assertEquals(EndpointAddress.parse("https://cp-1.lab:50000")?.hashCode(), EndpointAddress.parse("cp-1.lab")?.hashCode())
        assertNotEquals(EndpointAddress.parse("https://cp-1.lab"), EndpointAddress.parse("cp-1.lab"))
    }

    @Test
    fun whatTheLibraryRefusesIsNoAddress() {
        listOf(
            "", " ", "https://", "/", "cp-1.lab:port", "cp-1.lab:70000", "cp-1.lab:0", "[fd00::1", "[fd00::1]x", "[]", "[]:50000",
            "user@cp-1.lab", ":50000", "cp-1.lab/v1", "cp-1.lab?x", "cp-1.lab#x", "http://cp-1.lab", "HTTPS://cp-1.lab", "cp 1.lab",
            "cp-1.lab\\good.example", "10.0.0.1%32", "fe80::1%eth0", "[fe80::1%eth0]", "cp-1.läb", "[fd00::1]443", "cp-1.lab:+443",
            "cp-1.lab:٤٤٣",
            "[cp-1.lab]x:1", "https://[fd00::1]443",
        ).forEach { assertNull(EndpointAddress.parse(it), it) }
    }

    /** No host can be these, or the system would dial another address than is written: `10.1` is 10.0.0.1 to it. */
    @Test
    fun whatNoHostCanBeIsNoAddress() {
        val names = listOf("cp..lab", ".lab", ".", "cp-1.lab..", "x".repeat(64) + ".lab", List(127) { "a" }.joinToString(".") + ".a")
        val numbers = listOf("10.0.0", "10.1", "1", "010.0.0.1", "10.0.0.256", "10.0.0.1.", "1.2.3.4.5", "0x7f.1")
        val punycode = listOf("xn--127-.0.0.1", "xn--evil-.example", "XN--localhost-", "xn--", "a.xn--", "xn---abc", "xn--c.lab") +
            // A number beyond every code point, which would run over, and the halves of a surrogate pair, alone and after an "a".
            listOf("xn--a-999999999999999999a", "xn--ib9b", "xn--a-qo7g")
        val v6 =
            listOf("::::", ":::", "1::2::3", "1:2:3", "1:2:3:4:5:6:7:8:9", "1:2:3:4:5:6:7::8", "12345::1", "::10.0.0.256", "::10.0.0.1:1")
        (names + numbers + punycode).forEach { host ->
            listOf(host, "$host:50000", "https://$host").forEach { assertNull(EndpointAddress.parse(it), it) }
        }
        v6.forEach { host ->
            listOf(host, "[$host]", "[$host]:50000", "https://[$host]").forEach { assertNull(EndpointAddress.parse(it), it) }
        }
    }

    @Test
    fun whatAHostCanBeStaysAnAddress() {
        assertEquals("cp-1.lab.:50000", dialled("cp-1.lab."), "one dot may end a name")
        listOf(
            "node_1", "1.cp", "0xg", "xn--bcher-kva.example", "XN--P1AI", "xn--ls8h.lab",
            "x".repeat(
                63,
            ) + ".lab",
            "10.0.0.1", "0.0.0.0",
        ).forEach {
            assertEquals("$it:50000", dialled(it))
        }
        listOf("::", "::1", "fe80::1", "0:0:0:0:0:0:0:1", "1:2:3:4:5:6:7::", "::ffff:10.0.0.1", "1:2:3:4:5:6:10.0.0.1").forEach {
            assertEquals("[$it]:50000", dialled(it))
        }
    }
}
