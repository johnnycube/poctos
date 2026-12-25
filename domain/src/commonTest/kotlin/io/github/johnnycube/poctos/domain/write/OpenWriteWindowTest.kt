package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OpenWriteWindowTest {
    private val reauth = FakeReauth()
    private val lab = ClusterId("lab")
    private val clusters = FakeClusterRepository(listOf(Fixtures.cluster(id = lab.value)))
    private val authority = TestWriteAuthority(TestTime(), verifier = reauth, clusters = clusters)
    private val window = authority.window
    private val open = authority.openWriteWindow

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
        assertEquals(OpenWriteWindow.Result.ProofRejected, open(lab, proof(ClusterId("garage"))))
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

    /** The demo comes back under its id, and would find a window that nobody saw open. */
    @Test
    fun aClusterThatIsNotStoredGetsNoWindow() = runTest {
        val proof = proof()
        clusters.remove(lab)
        assertEquals(OpenWriteWindow.Result.Interrupted, open(lab, proof))
        assertTrue(window.windows.value.isEmpty())
    }

    @Test
    fun aRepositoryThatFailsLeavesNoWindow() = runTest {
        val broken = object : ClusterRepository by clusters {
            override suspend fun find(id: ClusterId) = error("the database is closed")
        }
        val other = TestWriteAuthority(TestTime(), verifier = reauth, clusters = broken)
        assertFailsWith<IllegalStateException> { other.openWriteWindow(lab, proof()) }
        assertTrue(other.window.windows.value.isEmpty())
    }

    @Test
    fun onlyTheVerifierTheWindowWasBuiltWithCounts() = runTest {
        val other = FakeReauth()
        val proof = (other.authenticate(ReauthPurpose.OpenWriteWindow(lab)) as Outcome.Success).value
        assertEquals(OpenWriteWindow.Result.ProofRejected, open(lab, proof), "a proof another verifier issued")
        val second = TestWriteAuthority(TestTime(), verifier = other, clusters = clusters)
        assertIs<OpenWriteWindow.Result.Opened>(second.openWriteWindow(lab, proof))
        assertFalse(window.isOpen(lab), "opening a second authority's window opens nothing here")
    }
}
