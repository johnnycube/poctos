package io.github.johnnycube.poctos.domain.usecase.lock

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UnlockAppTest {
    @Test
    fun unlocksTheVaultOrReportsWhy() = runTest {
        val vault = FakeCredentialVault(unlocked = false)
        val sessions = FakeClusterSessions()
        sessions.disposeAll()
        vault.unlockResult = Outcome.Failure(TalosFailure.AuthenticationCancelled)
        assertEquals(Outcome.Failure(TalosFailure.AuthenticationCancelled), UnlockApp(vault, sessions)())
        assertEquals(VaultState.Locked, vault.state.value)
        assertTrue(sessions.suspended, "no session opens before the user authenticated")
        vault.unlockResult = Outcome.Success(Unit)
        assertEquals(Outcome.Success(Unit), UnlockApp(vault, sessions)())
        assertEquals(VaultState.Unlocked, vault.state.value)
        assertFalse(sessions.suspended)
        assertEquals(1, sessions.resumeCount)
        assertEquals(1L, sessions.revision.value, "screens load again after the unlock")
    }
}

class LockAppTest {
    @Test
    fun closesEverySessionBeforeLockingTheVault() = runTest {
        val sessions = FakeClusterSessions()
        val vault = FakeCredentialVault()
        sessions.open(ClusterId("a"))
        val session = sessions.session(ClusterId("a"))
        LockApp(sessions, vault)()
        assertEquals(1, sessions.disposeAllCount)
        assertTrue(session.closed)
        assertTrue(sessions.live.value.isEmpty())
        assertEquals(VaultState.Locked, vault.state.value)
        assertTrue(sessions.suspended, "nothing reopens a session until the unlock")
    }
}
