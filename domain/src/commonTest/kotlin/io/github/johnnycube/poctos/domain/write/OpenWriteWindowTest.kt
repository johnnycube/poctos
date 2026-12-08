package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.TestTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OpenWriteWindowTest {
    private val window = WriteWindow(TestTime())
    private val reauth = FakeReauth()
    private val open = OpenWriteWindow(window, reauth)
    private val lab = ClusterId("lab")

    private suspend fun proof(cluster: ClusterId = lab): ReauthProof =
        (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value

    @Test
    fun aProofOpensTheWindowOnce() = runTest {
        val proof = proof()
        assertIs<OpenWriteWindow.Result.Opened>(open(lab, proof))
        window.close(lab)
        assertEquals(OpenWriteWindow.Result.ProofRejected, open(lab, proof))
        assertFalse(window.isOpen(lab))
    }

    @Test
    fun aProofForAnotherClusterOpensNothing() = runTest {
        assertEquals(OpenWriteWindow.Result.ProofRejected, open(lab, proof(ClusterId("edge"))))
        assertFalse(window.isOpen(lab))
    }

    @Test
    fun aForgedProofOpensNothing() = runTest {
        val forged = object : ReauthProof {
            override val purpose: ReauthPurpose = ReauthPurpose.OpenWriteWindow(lab)
        }
        assertEquals(OpenWriteWindow.Result.ProofRejected, open(lab, forged))
    }

    @Test
    fun aLockSinceTheEpochWasReadKeepsTheWindowClosed() = runTest {
        val epoch = window.lockEpoch
        val proof = proof()
        window.closeAll()
        assertEquals(OpenWriteWindow.Result.Interrupted, open(lab, proof, epoch))
        assertFalse(window.isOpen(lab))
        assertTrue(window.windows.value.isEmpty())
    }
}
