package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FailureTest {
    @Test
    fun theNetworkIsConnectivity() {
        assertTrue(TalosFailure.Unreachable("connection refused").isConnectivity)
        assertTrue(TalosFailure.Timeout.isConnectivity)
        assertTrue(TalosFailure.NoNodeAnswered(listOf("10.0.0.1"), TalosFailure.Timeout).isConnectivity)
    }

    /** The endpoint answered, in the wrong TLS: a failure of the setup, which the screens show as failed, not unknown. */
    @Test
    fun anEndpointWithoutTls13IsNotConnectivity() {
        assertFalse(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.0.0.1:50000 does not speak TLS 1.3").isConnectivity)
    }

    /** Polling pauses only for what asking again repeats. */
    @Test
    fun onlyATlsRefusalOrANameMissingOnEveryEndpointAndARefusedCertificateRepeatUntilFixed() {
        assertTrue(TalosFailure.TlsVersionUnsupported(everyEndpoint = true).repeatsUntilFixed)
        assertTrue(TalosFailure.ServerNameMismatch("lb.lab", listOf("10.0.0.1"), everyEndpoint = true).repeatsUntilFixed)
        assertFalse(TalosFailure.ServerNameMismatch("lb.lab", listOf("10.0.0.1"), everyEndpoint = false).repeatsUntilFixed)
        assertTrue(TalosFailure.Unauthenticated.repeatsUntilFixed)
        assertFalse(TalosFailure.TlsVersionUnsupported(everyEndpoint = false).repeatsUntilFixed)
        assertFalse(TalosFailure.Unreachable("connection refused").repeatsUntilFixed)
        assertFalse(TalosFailure.Timeout.repeatsUntilFixed)
        assertFalse(TalosFailure.PermissionDenied("not authorized").repeatsUntilFixed)
        assertFalse(TalosFailure.UnknownResourceType("Disks.block.talos.dev").repeatsUntilFixed)
    }

    /** The endpoint answered with a certificate of the cluster that lacks its name, a setup to fix. */
    @Test
    fun aNameMissingFromTheCertificateIsNotConnectivity() {
        assertFalse(TalosFailure.ServerNameMismatch("lb.lab", listOf("10.0.0.1"), everyEndpoint = true).isConnectivity)
    }

    /**
     * Beside an endpoint out of reach, talos-kmp reports the other endpoint's missing name. The machine is
     * out of reach all the same: a reboot behind it is followed, and the cluster's health is unknown, not failed.
     */
    @Test
    fun aNameMissingOnlyBesideAnEndpointOutOfReachIsConnectivity() {
        assertTrue(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.2"), everyEndpoint = false).isConnectivity)
        assertFalse(TalosFailure.ServerNameMismatch("talos.lan", listOf("10.0.0.2"), everyEndpoint = false).repeatsUntilFixed)
    }

    @Test
    fun anUnknownResourceTypeIsNotConnectivity() {
        assertFalse(TalosFailure.UnknownResourceType("Disks.block.talos.dev").isConnectivity)
    }

    /** A setup to fix: the cluster's own list of endpoints, which no network heals. */
    @Test
    fun anEndpointThatIsNoAddressRepeatsUntilFixed() {
        assertTrue(TalosFailure.InvalidEndpoint("cp..lab").repeatsUntilFixed)
        assertFalse(TalosFailure.InvalidEndpoint("cp..lab").isConnectivity)
    }

    /** Nobody was asked: unknown, not failed; and asking again every 30 seconds names the machine no better. */
    @Test
    fun aMachineWithoutANameGaveNoAnswerAndNeverWill() {
        assertTrue(TalosFailure.UnaskableNode.gaveNoAnswer)
        assertTrue(TalosFailure.UnaskableNode.repeatsUntilFixed)
        assertFalse(TalosFailure.UnaskableNode.isConnectivity)
    }
}
