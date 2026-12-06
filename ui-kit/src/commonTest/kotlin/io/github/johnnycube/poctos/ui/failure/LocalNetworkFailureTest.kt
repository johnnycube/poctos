package io.github.johnnycube.poctos.ui.failure

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.TalosFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

class LocalNetworkFailureTest {
    private fun denied(permission: LocalNetworkPermission) = TalosFailure.LocalNetworkDenied("192.168.10.100", permission)

    @Test
    fun theTextExplainsFirstThenSaysItWasDeniedThenWhereToAllowIt() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent {
            Column {
                Text(failureText(denied(LocalNetworkPermission.NOT_ASKED)))
                Text(failureText(denied(LocalNetworkPermission.DENIED)))
                Text(failureText(denied(LocalNetworkPermission.DENIED_PERMANENTLY)))
            }
        }
        onNodeWithText(
            "poctos needs local network access to reach clusters on your LAN. 192.168.10.100 is on your local network.",
        ).assertExists()
        onNodeWithText("Local network access is denied, so poctos cannot reach 192.168.10.100 on your LAN.").assertExists()
        onNodeWithText(
            "Local network access is denied and Android no longer asks. Allow it for poctos in the app settings to reach 192.168.10.100.",
        ).assertExists()
    }

    @Test
    fun theActionGrantsAccessInPlaceInsteadOfRetrying() = runComposeUiTest(testTimeout = 5.minutes) {
        var resolved = 0
        var retried = 0
        setContent { FailureAction(denied(LocalNetworkPermission.DENIED), onRetry = { retried++ }, onResolve = { resolved++ }) }
        onNodeWithText("Grant access").performClick()
        assertEquals(1, resolved)
        assertEquals(0, retried)
    }

    @Test
    fun afterDontAskAgainTheActionOpensTheSettings() = runComposeUiTest(testTimeout = 5.minutes) {
        var resolved = 0
        setContent { FailureAction(denied(LocalNetworkPermission.DENIED_PERMANENTLY), onRetry = {}, onResolve = { resolved++ }) }
        onNodeWithText("Open settings").performClick()
        assertEquals(1, resolved)
    }
}
