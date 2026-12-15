package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.write.ReauthProof
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import javax.crypto.Cipher
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class KeystoreReauthVerifierTest {
    private val time = TestTime()
    private val authenticator = FakeAuthenticator()
    private val key = SoftwareWrappingKey()
    private val verifier = KeystoreReauthVerifier(key, authenticator, time, EmptyCoroutineContext, { AuthPrompt("Confirm") })
    private val openLab = ReauthPurpose.OpenWriteWindow(ClusterId("lab"))
    private val openEdge = ReauthPurpose.OpenWriteWindow(ClusterId("edge"))

    private suspend fun proof(purpose: ReauthPurpose): ReauthProof = (verifier.authenticate(purpose) as Outcome.Success).value

    @Test
    fun `a proof is redeemed once, for its purpose only`() = runTest {
        val proof = proof(openLab)
        assertTrue(verifier.redeem(proof, openLab))
        assertFalse(verifier.redeem(proof, openLab))

        val other = proof(openLab)
        assertFalse(verifier.redeem(other, openEdge))
        assertFalse(verifier.redeem(other, openLab), "a proof offered for the wrong purpose is spent")
    }

    @Test
    fun `a proof expires after 30 seconds on the monotonic clock`() = runTest {
        val fresh = proof(openLab)
        time.advanceBy(30.seconds)
        assertTrue(verifier.redeem(fresh, openLab))

        val stale = proof(openLab)
        time.advanceBy(31.seconds)
        assertFalse(verifier.redeem(stale, openLab))
    }

    @Test
    fun `no proof without a completed prompt`() = runTest {
        authenticator.answer = { AuthResult.Cancelled }
        assertEquals(Outcome.Failure(TalosFailure.AuthenticationCancelled), verifier.authenticate(openLab))
        authenticator.answer = { AuthResult.Failed("lockout") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("lockout")), verifier.authenticate(openLab))
        authenticator.answer = { AuthResult.Unavailable("no screen lock") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("no screen lock")), verifier.authenticate(openLab))
    }

    @Test
    fun `every prompt uses the key once, so an earlier unlock does not count`() = runTest {
        proof(openLab)
        proof(openLab)
        assertEquals(2, authenticator.prompts.size)
    }

    @Test
    fun `an invalidated key gives no proof`() = runTest {
        key.invalidate()
        assertEquals(Outcome.Failure(TalosFailure.VaultKeyInvalidated), verifier.authenticate(openLab))
        assertTrue(authenticator.prompts.isEmpty())
    }

    @Test
    fun `proofs it did not issue and proofs from before a lock are rejected`() = runTest {
        val forged = object : ReauthProof {
            override val purpose: ReauthPurpose = openLab
        }
        assertFalse(verifier.redeem(forged, openLab))

        val issued = proof(openLab)
        verifier.revokeAll()
        assertFalse(verifier.redeem(issued, openLab))
    }

    /** P2-31: a finger accepted in the moment the lock closes the prompt uses no key and gives no proof. */
    @Test
    fun `a prompt answered after its caller was cancelled authenticates nothing`() = runTest {
        var cipher: Cipher? = null
        lateinit var asking: Job
        authenticator.answer = {
            cipher = it
            asking.cancel()
            AuthResult.Authenticated(it)
        }
        var answer: Outcome<ReauthProof>? = null
        asking = launch(start = CoroutineStart.LAZY) { answer = verifier.authenticate(openLab) }
        asking.join()
        assertNull(answer)
        // GCM gives one operation per cipher: that this one still works says the verifier made none with it.
        assertEquals(1 + 16, checkNotNull(cipher).doFinal(ByteArray(1)).size)
    }

    @Test
    fun `the prompt names the purpose`() = runTest {
        val described = KeystoreReauthVerifier(SoftwareWrappingKey(), authenticator, time, EmptyCoroutineContext, { AuthPrompt("$it") })
        described.authenticate(openEdge)
        assertEquals(openEdge.toString(), authenticator.prompts.single().title)
    }
}
