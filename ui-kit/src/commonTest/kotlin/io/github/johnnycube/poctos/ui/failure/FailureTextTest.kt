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
}
