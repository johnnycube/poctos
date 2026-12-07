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
            }
        }

        onNodeWithText("The certificate's roles do not allow this: not authorized").assertExists()
        onNodeWithText("The node answered UNAVAILABLE: etcd is not running").assertExists()
        onNodeWithText("The node did not answer in time.").assertExists()
        onNodeWithText("The node rejected the client certificate.").assertExists()
    }

    /** Not the unreachable sentence: the network is fine, and a retry cannot help until the endpoint changes. */
    @Test
    fun anEndpointWithoutTls13SaysWhatAnswersThereInstead() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent { Text(failureText(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.0.0.1:50000 does not speak TLS 1.3"))) }

        onNodeWithText(TLS_VERSION).assertExists()
    }

    private companion object {
        const val TLS_VERSION = "The endpoint does not speak TLS 1.3, which every Talos node speaks, so something other than " +
            "the node answers there: a proxy or load balancer that ends TLS, or another service on that address and port. " +
            "Check the endpoints of the talosconfig."
    }
}
