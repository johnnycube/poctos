package io.github.johnnycube.poctos.ui.failure

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import io.github.johnnycube.poctos.domain.model.TalosFailure
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

class FailureTextTest {
    @Test
    fun everyFailureHasASentenceWithTheServersWords() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent {
            Column {
                Text(failureText(TalosFailure.PermissionDenied("not authorized")))
                Text(failureText(TalosFailure.Server("UNAVAILABLE", "etcd is not running")))
                Text(failureText(TalosFailure.Timeout))
                Text(failureText(TalosFailure.Unauthenticated))
                Text(failureText(TalosFailure.ClientKeyUnreadable))
            }
        }

        onNodeWithText("The certificate's roles do not allow this: not authorized").assertExists()
        onNodeWithText("The node answered UNAVAILABLE: etcd is not running").assertExists()
        onNodeWithText("The node did not answer in time.").assertExists()
        onNodeWithText("The node rejected the client certificate.").assertExists()
        onNodeWithText(
            "poctos cannot read the client key of this cluster. Remove the cluster and import its talosconfig again.",
        ).assertExists()
    }

    /**
     * Not the unreachable sentence: something answered, and asking again cannot help until the endpoint or the network
     * changes. A firewall that inspects TLS is named too: on a hotel or company network another network heals it.
     */
    @Test
    fun anEndpointWithoutTls13SaysWhatAnswersThereInstead() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent { Text(failureText(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.0.0.1:50000 does not speak TLS 1.3"))) }

        onNodeWithText(TLS_VERSION).assertExists()
    }

    /** Says which name is missing, where to add it, that no reboot is needed, and which names the certificate has. */
    @Test
    fun aNameMissingFromTheCertificateSaysWhereToAddIt() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent {
            Column {
                Text(failureText(TalosFailure.ServerNameMismatch("k8s-lb.example", listOf("talos-cp-1", "10.0.0.1"), everyEndpoint = true)))
                Text(failureText(TalosFailure.ServerNameMismatch("::1", emptyList(), everyEndpoint = false)))
            }
        }

        onNodeWithText(
            "The endpoint's certificate does not name k8s-lb.example. Add the name to machine.certSANs; no reboot is needed. " +
                "The certificate names talos-cp-1, 10.0.0.1.",
        ).assertExists()
        onNodeWithText(
            "The endpoint's certificate does not name ::1. Add the name to machine.certSANs; no reboot is needed. " +
                "The certificate names no host.",
        ).assertExists()
    }

    /** Names the endpoint last, so that a long one hides nothing of what to do. */
    @Test
    fun anEndpointThatIsNoAddressIsNamedWithTheWayOut() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent { Text(failureText(TalosFailure.InvalidEndpoint("cp..lab"))) }

        onNodeWithText(
            "poctos cannot connect to this cluster: none of its endpoints is a hostname or a full address. Import a corrected " +
                "talosconfig, then remove this cluster. The first endpoint is “cp..lab”.",
        ).assertExists()
    }

    /** Where the failure is the whole screen, the three that meet a user away from home say what to do; the others as ever. */
    @Test
    fun theFailureOfAScreenSaysWhatToDo() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent {
            Column {
                Text(failureAdvice(TalosFailure.Unreachable("x")))
                Text(failureAdvice(TalosFailure.Timeout))
                Text(failureAdvice(TalosFailure.Unauthenticated))
                Text(failureAdvice(TalosFailure.PermissionDenied("not authorized")))
                Text(failureAdvice(TalosFailure.NoNodeAnswered(listOf("10.20.0.11"), TalosFailure.Unreachable("x"))))
            }
        }

        val unreachable = "The node cannot be reached, or its certificate is not from the cluster CA. " +
            "Check the machine, and this phone's Wi-Fi or VPN."
        onNodeWithText(unreachable).assertExists()
        onNodeWithText(
            "The node did not answer in time. It may be busy or restarting, or this phone's Wi-Fi or VPN does not reach it.",
        ).assertExists()
        onNodeWithText("The node rejected the client certificate. Import a new talosconfig.").assertExists()
        onNodeWithText("The certificate's roles do not allow this: not authorized").assertExists()
        onNodeWithText(
            "poctos asked 10.20.0.11 and the cluster's endpoint for the list of machines. None of them answered. $unreachable",
        ).assertExists()
    }

    /** Who was asked for the list of the machines, as the talosconfig names them. */
    @Test
    fun aListNobodyGaveNamesWhoWasAsked() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent { Text(failureText(TalosFailure.NoNodeAnswered(listOf("10.20.0.11", "10.20.0.12"), TalosFailure.Timeout))) }

        onNodeWithText(
            "poctos asked 10.20.0.11, 10.20.0.12 and the cluster's endpoint for the list of machines. None of them answered. " +
                "The node did not answer in time.",
        ).assertExists()
    }

    private companion object {
        const val TLS_VERSION = "The endpoint does not speak TLS 1.3, which every Talos node speaks, so something other than " +
            "the node answers there: a proxy or load balancer that ends TLS, a firewall that inspects TLS, or another service " +
            "on that address and port. Check the endpoints of the talosconfig, or try another network."
    }
}
