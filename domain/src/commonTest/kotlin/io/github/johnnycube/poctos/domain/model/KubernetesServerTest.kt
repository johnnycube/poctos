package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The address of a Kubernetes API server that may leave poctos: a node reports it, so every form is hostile until read. */
class KubernetesServerTest {
    private fun url(host: String, port: Long = 6443): String? = KubernetesServer.of(host, port)?.url

    /** The rows of the spike's table: what `talosctl kubeconfig` writes as `server:`. */
    @Test
    fun theUrlIsTheOneTalosctlWrites() {
        assertEquals("https://10.64.4.2:6443", url("10.64.4.2"))
        assertEquals("https://k8s.example:6443", url("k8s.example"))
        assertEquals("https://k8s.example:16443", url("k8s.example", 16443))
        assertEquals("https://k8s.example", url("k8s.example", 443), "https's own port is left out")
        assertEquals("https://[fd00:64::2]:6443", url("fd00:64::2"), "an IPv6 address stands in brackets")
        assertEquals("https://[fd00:64::2]", url("fd00:64::2", 443))
    }

    @Test
    fun caseAndOneTrailingDotAreNormalised() {
        assertEquals("https://k8s.example:6443", url("K8s.Example."))
        assertEquals("https://[fd00::ab]:6443", url("FD00::AB"))
        assertNull(url("k8s.example.."))
        assertNull(url("."))
        assertNull(url("10.0.0.1."), "an address has no trailing dot")
    }

    @Test
    fun thePortIsARealOne() {
        assertNotNull(url("k8s.example", 1))
        assertNotNull(url("k8s.example", 65535))
        listOf(0L, -1L, 65536L, 4294973739L, Long.MAX_VALUE, Long.MIN_VALUE).forEach { assertNull(url("k8s.example", it), "$it") }
    }

    /** The node's own API server says nothing about where the phone finds the cluster. */
    @Test
    fun loopbackAndNoAddressAreRefused() {
        listOf(
            "", "localhost", "LOCALHOST", "localhost.", "k8s.localhost", "127.0.0.1", "127.255.0.9", "0.0.0.0",
            "::1", "0:0:0:0:0:0:0:1", "0000::0001", "::", "::ffff:127.0.0.1", "::ffff:7f00:1", "::ffff:0.0.0.0", "::127.0.0.1",
        ).forEach { assertNull(url(it), it) }
        assertNotNull(url("localhost.example"), "only the last label makes a local name")
        assertNotNull(url("::ffff:10.0.0.1"))
    }

    /** Other spellings of an IPv4 address, which some resolvers read as one, are neither an address nor a name. */
    @Test
    fun aNumberIsNoName() {
        listOf(
            "127.1", "2130706433", "0x7f.1", "0x7f000001", "10.0.0.256", "10.0.0.01", "10.0.0", "1.2.3.4.5", "k8s.1", "k8s.0x1f",
        ).forEach {
            assertNull(url(it), it)
        }
    }

    @Test
    fun onlyAHostIsAHost() {
        listOf(
            "https://k8s.example", "k8s.example/path", "k8s.example/", "user@k8s.example", "k8s.example:6443", "k8s.example?x",
            "k8s.example#x",
            " k8s.example", "k8s.example ", "k8s example", "k8s.example\n", "k8s\u0000.example", "k8s\t.example", "k8s\u007f.example",
            "[fd00::1]", "[fd00::1", "fd00::1]", "fe80::1%eth0", "fe80::1%25eth0", "k8s%2eexample", "k8s\\example",
            "k8s_api.example", "-k8s.example", "k8s-.example", "k8s..example", ".k8s.example",
            // Look-alikes: marks, a Cyrillic letter, full-width letter, dot and digits, and the Kelvin sign, which lower-cases to k.
            "k8s\u202eexample", "k8s\u200b.example", "k8\u0455.example", "\uff4b8s.example", "k8s\u3002example", "\u212a8s.example",
            "\uff11\uff10.0.0.1",
        ).forEach { assertNull(url(it), it) }
    }

    @Test
    fun aBrokenIpv6AddressIsRefused() {
        listOf(
            ":", ":::", "1:2:3:4:5:6:7", "1:2:3:4:5:6:7:8:9", "1::2::3", "fd00::12345", "fd00::g", ":1::2", "1::2:", "1:2:3:4:5:6:7:8::",
            "fd00::-1", "-1::2", "fd00:-0::1", "fd00::1.2.3", "fd00::1.2.3.256", "1.2.3.4::", "1:2:3:4:5:6:7:1.2.3.4",
        ).forEach { assertNull(url(it), it) }
        listOf("1:2:3:4:5:6:7:8", "1::", "::2", "1:2:3:4:5:6:1.2.3.4", "fd00::1.2.3.4").forEach { assertNotNull(url(it), it) }
    }

    @Test
    fun theLengthIsCapped() {
        val label = "a".repeat(63)
        assertNotNull(url("$label.example"))
        assertNull(url("a$label.example"), "a label of 64")
        // 8 for https:// and 5 for :6443 leave 242 characters under the contract's cap on an address.
        val longest = "$label.$label.$label.${"a".repeat(50)}"
        assertEquals(KubernetesServer.MAX_URL_LENGTH, url(longest)?.length)
        assertNull(url(longest + "a"))
        assertNull(url("$label.$label.$label.${"a".repeat(62)}"), "254 characters are no name")
        assertNull(url("a.".repeat(1_000_000)), "refused by its length alone")
    }
}
