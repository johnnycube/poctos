package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FailureTest {
    @Test
    fun theNetworkIsConnectivity() {
        assertTrue(TalosFailure.Unreachable("connection refused").isConnectivity)
        assertTrue(TalosFailure.Timeout.isConnectivity)
    }

    /** The endpoint answered, in the wrong TLS: a failure of the setup, which the screens show as failed, not unknown. */
    @Test
    fun anEndpointWithoutTls13IsNotConnectivity() {
        assertFalse(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.0.0.1:50000 does not speak TLS 1.3").isConnectivity)
    }

    @Test
    fun anUnknownResourceTypeIsNotConnectivity() {
        assertFalse(TalosFailure.UnknownResourceType("Disks.block.talos.dev").isConnectivity)
    }
}
