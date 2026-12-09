package io.github.johnnycube.poctos.domain.usecase.lock

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

class UnlockAppOvertakenTest {
    @Test
    fun anUnlockThatALockOvertookUnlocksTheVaultButLeavesTheSessionsClosed() = runTest {
        val vault = FakeCredentialVault(unlocked = false)
        val sessions = FakeClusterSessions()
        sessions.disposeAll()
        assertEquals(Outcome.Success(Unit), UnlockApp(vault, sessions)(stillWanted = { false }))
        assertTrue(sessions.suspended)
        assertEquals(0, sessions.resumeCount)
        assertEquals(0L, sessions.revision.value)
    }
}

class LockAppTest {
    @Test
    fun closesEverySessionBeforeLockingTheVault() = runTest {
        val sessions = FakeClusterSessions()
        val vault = FakeCredentialVault()
        sessions.open(ClusterId("a"))
        val session = sessions.session(ClusterId("a"))
        LockApp(sessions, vault, TestWriteAuthority().window)()
        assertEquals(1, sessions.disposeAllCount)
        assertTrue(session.closed)
        assertTrue(sessions.live.value.isEmpty())
        assertEquals(VaultState.Locked, vault.state.value)
        assertTrue(sessions.suspended, "nothing reopens a session until the unlock")
    }

    @Test
    fun closesEveryWriteWindowFirst() = runTest {
        val window = TestWriteAuthority(TestTime()).window
        val epoch = window.lockEpoch
        window.open(ClusterId("a"), epoch)
        LockApp(FakeClusterSessions(), FakeCredentialVault(), window)()
        assertTrue(window.windows.value.isEmpty())
        assertTrue(window.lockEpoch != epoch, "every ticket confirmed before the lock is void")
    }
}

class WhileUnlockedTest {
    private val sessions = FakeClusterSessions()
    private val whileUnlocked = WhileUnlocked(sessions)
    private val id = ClusterId("a")

    @Test
    fun aLockCancelsACallHeldOpenAndItsAnswerNeverArrives() = runTest {
        val session = sessions.session(id).apply { hold() }
        var answer: Outcome<*>? = null
        val load = launch { whileUnlocked { answer = (sessions.open(id) as Outcome.Success).value.version("n1") } }
        runCurrent()
        LockApp(sessions, FakeCredentialVault(), TestWriteAuthority().window)()
        assertEquals(listOf<Pair<TalosCall, String?>>(TalosCall.VERSION to "n1"), session.cancelled)
        assertEquals(0, session.inFlightAtClose, "the call ended before its session closed")
        runCurrent()
        assertTrue(load.isCompleted)
        assertNull(answer)
    }

    @Test
    fun anAnswerThatArrivesAfterTheLockAnywayIsDropped() = runTest {
        // A gateway that cannot stop its call and answers on the caller's thread: the use case drops the answer.
        val session = sessions.session(id).apply {
            hold()
            ignoresCancellation = true
        }
        var answer: Outcome<*>? = null
        launch { whileUnlocked { answer = LoadMachineStatus(sessions)(id, "n1") } }
        runCurrent()
        sessions.disposeAll()
        session.release()
        runCurrent()
        assertNull(answer)
    }

    @Test
    fun theCallersOwnCancellationStillCancelsIt() = runTest {
        sessions.session(id).hold()
        var after = false
        val load = launch {
            whileUnlocked { (sessions.open(id) as Outcome.Success).value.version("n1") }
            after = true
        }
        runCurrent()
        load.cancelAndJoin()
        assertTrue(load.isCancelled)
        assertFalse(after)
    }

    @Test
    fun nothingStartsWhileLockedAndTheUnlockLetsWorkRunAgain() = runTest {
        sessions.disposeAll()
        var runs = 0
        whileUnlocked { runs++ }
        assertEquals(0, runs)
        sessions.resume()
        whileUnlocked { runs++ }
        assertEquals(1, runs)
    }
}
