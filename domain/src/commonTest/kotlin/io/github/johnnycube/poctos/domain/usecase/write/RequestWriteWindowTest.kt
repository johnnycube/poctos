package io.github.johnnycube.poctos.domain.usecase.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class RequestWriteWindowTest {
    private fun request(kit: WriteKit) = RequestWriteWindow(kit.clusters, kit.window, kit.reauth, kit.authority.openWriteWindow)

    @Test
    fun aFreshAuthenticationForThisClusterOpensTenMinutes() = runTest {
        val kit = WriteKit()
        assertEquals(WindowRequest.Opened(10.minutes), request(kit)(kit.cluster.id))
        assertEquals(listOf<ReauthPurpose>(ReauthPurpose.OpenWriteWindow(kit.cluster.id)), kit.reauth.prompts)
        assertTrue(kit.window.isOpen(kit.cluster.id))
    }

    @Test
    fun eachWindowAsksAgain() = runTest {
        val kit = WriteKit()
        request(kit)(kit.cluster.id)
        kit.window.close(kit.cluster.id)
        request(kit)(kit.cluster.id)
        assertEquals(2, kit.reauth.prompts.size)
    }

    @Test
    fun aDismissedPromptOpensNothing() = runTest {
        val kit = WriteKit()
        kit.reauth.failure = TalosFailure.AuthenticationCancelled
        assertEquals(WindowRequest.Cancelled, request(kit)(kit.cluster.id))
        assertFalse(kit.window.isOpen(kit.cluster.id))
    }

    @Test
    fun aFailedPromptSaysWhy() = runTest {
        val kit = WriteKit()
        kit.reauth.failure = TalosFailure.VaultKeyInvalidated
        assertEquals(WindowRequest.Failed(TalosFailure.VaultKeyInvalidated), request(kit)(kit.cluster.id))
    }

    @Test
    fun aLockWhileThePromptIsUpKeepsTheWindowClosed() = runTest {
        val kit = WriteKit()
        kit.reauth.duringPrompt = { kit.window.closeAll() }
        assertEquals(WindowRequest.Cancelled, request(kit)(kit.cluster.id))
        assertFalse(kit.window.isOpen(kit.cluster.id))
    }

    @Test
    fun aRemovalWhileThePromptIsUpKeepsTheWindowClosed() = runTest {
        val kit = WriteKit()
        kit.reauth.duringPrompt = { kit.clusters.remove(kit.cluster.id) }
        assertEquals(WindowRequest.Cancelled, request(kit)(kit.cluster.id))
        assertFalse(kit.window.isOpen(kit.cluster.id))
    }

    @Test
    fun aReaderGetsNoWindowAndNoPrompt() = runTest {
        val kit = WriteKit(TalosRole.READER)
        assertEquals(WindowRequest.NotAllowed, request(kit)(kit.cluster.id))
        assertTrue(kit.reauth.prompts.isEmpty())
    }

    @Test
    fun anUnknownClusterGetsNoPrompt() = runTest {
        val kit = WriteKit()
        assertEquals(WindowRequest.Failed(TalosFailure.UnknownCluster(ClusterId("x"))), request(kit)(ClusterId("x")))
        assertTrue(kit.reauth.prompts.isEmpty())
    }
}
