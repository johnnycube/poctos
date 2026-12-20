package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.internal.idn.Punycode
import java.text.Normalizer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The domain's reading of an endpoint is the library's: the screens show, and the write fence compares, the
 * address talos-kmp dials. The domain keeps a copy because it has no library; this holds the copy to the parser, form by
 * form, the refused ones included.
 */
class EndpointAddressTest {
    @Test
    fun theDomainDialsWhatTheLibraryDials() {
        val forms = listOf(
            "10.0.0.10", "10.0.0.10:50001", "CP-1.Lab", " cp-1.lab ", "cp-1.lab:50000", "cp-1.lab:50000//", "fd00::1", "[FD00::1]",
            "[fd00::1]:6443", "cp_1.lab:0443", "xn--bcher-kva.example", "https://cp-1.lab", "https://cp-1.lab/", "https://cp-1.lab:8443/",
            "https://cp-1.lab:50000",
            "https://[fd00::1]/", "https://[fd00::1]:50000", "https://fd00::1", "https://[::1]", "https://10.0.0.10//",
            "cp-1.lab.", "cp-1.lab.:50001", "::ffff:10.0.0.1", "[1:2:3:4:5:6:7::]:50001", "1.cp",
            NAME_OF_253, "XN--BCHER-KVA.example", "xn--p1ai", "xn--fiqs8s", "xn--mgbaam7a8h", "xn--ls8h.lab",
        )
        forms.forEach { form ->
            val library = TalosEndpoint.parse(form)
            val domain = EndpointAddress.parse(form)
            assertEquals(library.toString(), domain?.toString(), form)
            assertEquals(library.writtenAsUrl, domain?.writtenAsUrl, form)
        }
    }

    @Test
    fun theDomainRefusesWhatTheLibraryRefuses() {
        listOf(
            "", " ", "https://", "/", "cp-1.lab:port", "cp-1.lab:70000", "cp-1.lab:0", "[fd00::1", "[fd00::1]x", "[]", "[]:50000",
            "user@cp-1.lab", ":50000", "cp-1.lab/v1", "cp-1.lab?x", "cp-1.lab#x", "http://cp-1.lab", "HTTPS://cp-1.lab", "cp 1.lab",
            "cp-1.lab\\good.example", "10.0.0.1%32", "fe80::1%eth0", "[fe80::1%eth0]", "cp-1.läb", "[fd00::1]443", "cp-1.lab:+443",
            "cp-1.lab:٤٤٣",
            "[cp-1.lab]x:1", "https://[fd00::1]443",
            "a..b", ".a", "::::", "10.0.0", "10.1", "010.0.0.1", "10.0.0.256", "0x7f.1", "[1:2:3]:50000", "https://[::10.0.0.256]",
            "0X7f", "1:2:3:4:5:6:7::8", NAME_OF_253 + "a", "xn--127-.0.0.1", "xn--evil-.example", "XN--localhost-", "xn--", "a.xn--",
            "xn---abc", "xn--c.lab", "xn--a_b-kva", "xn--99999999",
            "xn--a-999999999999999999a", "xn--ib9b", "xn--a-qo7g",
        ).forEach { form ->
            assertNull(runCatching { TalosEndpoint.parse(form) }.getOrNull(), "the library reads $form")
            assertNull(EndpointAddress.parse(form), form)
        }
    }

    /** Which hosts there are is a rule of many parts, so it is compared over many texts, right ones and nearly right ones. */
    @Test
    fun theDomainAndTheLibraryTakeTheSameHosts() {
        val random = Random(SEED)
        val names =
            listOf(
                ".", ".", "a", "B", "-", "_", "0", "9", "255", "256", "0x7f",
                "x".repeat(
                    62,
                ),
                "y".repeat(63), "%", "ö", "xn--", "xn--bcher-kva",
            )
        val groups = listOf("", "", "0", "1", "ab", "ffff", "12345", "g", "10.0.0.1", "10.0.0.256", "01.2.3.4", "1.2.3")
        val hosts = List(ROUNDS) { List(random.nextInt(1, 9)) { names.random(random) }.joinToString("") } +
            List(ROUNDS) { List(4) { listOf("0", "1", "10", "010", "255", "256", "0x1").random(random) }.joinToString(".") } +
            List(ROUNDS) { List(random.nextInt(2, 10)) { groups.random(random) }.joinToString(":") } +
            List(ROUNDS) {
                "xn--" +
                    List(random.nextInt(0, 9)) { ("abcdefghijklmnopqrstuvwxyz0123456789" + "-----").random(random) }.joinToString("")
            } +
            List(ROUNDS) {
                "xn--bcher-kva.xn--mgbaam7a8h".let {
                    it.replaceRange(random.nextInt(it.length).let { at -> at..at }, "abz019-_.".random(random).toString())
                }
            }
        var taken = 0
        var notComposed = 0
        hosts.forEach { host ->
            listOf(host, "https://$host/", "[$host]:50001").forEach { form ->
                val library = runCatching { TalosEndpoint.parse(form) }.getOrNull()
                val domain = EndpointAddress.parse(form)
                if (library == null && domain != null && "xn--" in host.lowercase()) {
                    // The one rule the domain lacks: the name decodes, but not to the composed form. OkHttp does not dial it at all.
                    val decoded = assertNotNull(Punycode.decode(host.lowercase()), form)
                    assertFalse(Normalizer.isNormalized(decoded, Normalizer.Form.NFC), form)
                    assertNull("https://$host/".toHttpUrlOrNull(), form)
                    notComposed++
                } else {
                    assertEquals(library?.toString(), domain?.toString(), form)
                }
                if (library != null) taken++
            }
        }
        assertTrue(taken in ROUNDS / 10..hosts.size * 2, "$taken of ${hosts.size * 3} texts are endpoints")
        assertTrue(notComposed < ROUNDS / 20, "$notComposed texts pass the domain alone")
    }

    /** The one known difference, see HostSyntax.kt: an e and a combining accent, which is not the composed form. */
    @Test
    fun aNameThatIsNotInTheComposedFormPassesTheDomainAlone() {
        assertNull(runCatching { TalosEndpoint.parse("xn--e-xbb") }.getOrNull())
        assertEquals("xn--e-xbb", EndpointAddress.parse("xn--e-xbb")?.host)
        assertNull("https://xn--e-xbb/".toHttpUrlOrNull())
    }

    private companion object {
        const val SEED = 20261220
        const val ROUNDS = 10_000
        val NAME_OF_253 = List(4) { "n".repeat(if (it == 0) 61 else 63) }.joinToString(".")
    }
}
