package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
            "[fd00::1]:6443", "cp_1.lab:0443", "xn--bcher-kva.example", "https://cp-1.lab", "https://cp-1.lab/", "https://cp-1.lab:8443/", "https://cp-1.lab:50000",
            "https://[fd00::1]/", "https://[fd00::1]:50000", "https://fd00::1", "https://[::1]", "https://10.0.0.10//",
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
            "cp-1.lab\\good.example", "10.0.0.1%32", "fe80::1%eth0", "[fe80::1%eth0]", "cp-1.läb", "[fd00::1]443", "cp-1.lab:+443", "cp-1.lab:٤٤٣",
            "[cp-1.lab]x:1", "https://[fd00::1]443",
        ).forEach { form ->
            assertNull(runCatching { TalosEndpoint.parse(form) }.getOrNull(), "the library reads $form")
            assertNull(EndpointAddress.parse(form), form)
        }
    }
}
