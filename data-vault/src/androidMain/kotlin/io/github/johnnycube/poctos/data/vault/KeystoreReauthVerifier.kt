package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.write.ReauthProof
import io.github.johnnycube.poctos.domain.write.ReauthProofVerifier
import io.github.johnnycube.poctos.domain.write.ReauthPrompt
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.SecureRandom
import kotlin.coroutines.CoroutineContext
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The only issuer of [ReauthProof]s and their verifier, as in pock8s.
 *
 * [authenticate] shows the strong biometric or device credential prompt for one purpose with the vault key's cipher as
 * `CryptoObject`, and issues a proof only if the Keystore then performs one encryption with it: a prompt callback alone
 * proves nothing, the hardware-enforced per-use key does. So an unlock a minute ago does not count; every window asks
 * again. A proof is bound to its purpose, valid for [validity] on the monotonic clock, redeemable once, and dropped on
 * lock ([revokeAll]).
 */
class KeystoreReauthVerifier(
    private val vaultKey: WrappingKey,
    private val authenticator: UserAuthenticator,
    private val timeSource: TimeSource.WithComparableMarks,
    private val ioContext: CoroutineContext,
    private val promptFor: (ReauthPurpose) -> AuthPrompt,
    private val validity: Duration = VALIDITY,
) : ReauthProofVerifier, ReauthPrompt {
    private class IssuedProof(override val purpose: ReauthPurpose, val issuedAt: ComparableTimeMark) : ReauthProof {
        override fun toString(): String = "ReauthProof(${purpose::class.simpleName})"
    }

    private val mutex = Mutex()
    private val outstanding = mutableListOf<IssuedProof>()
    private val random = SecureRandom()

    /**
     * Prompts for [purpose]; cancelling the call closes the prompt. Fails with `AuthenticationCancelled`,
     * `VaultKeyInvalidated`, `KeystoreUnavailable`, `NoScreenLock`, `TooManyTries`, `PromptClosed` or `Unexpected`. It never
     * makes a key: a new one in place of a lost one would open this window and close the vault for
     * good, whose content key the lost one wrapped.
     */
    override suspend fun authenticate(purpose: ReauthPurpose): Outcome<ReauthProof> {
        val cipher = try {
            withContext(ioContext) { vaultKey.encryptCipher() }
        } catch (_: WrappingKeyInvalidatedException) {
            return Outcome.Failure(TalosFailure.VaultKeyInvalidated)
        } catch (_: GeneralSecurityException) {
            return Outcome.Failure(TalosFailure.KeystoreUnavailable)
        }
        val unlocked = when (val result = authenticator.authenticate(promptFor(purpose), cipher)) {
            is AuthResult.Authenticated -> result.cipher
            AuthResult.Cancelled -> return Outcome.Failure(TalosFailure.AuthenticationCancelled)
            AuthResult.NoScreenLock -> return Outcome.Failure(TalosFailure.NoScreenLock)
            AuthResult.TooManyTries -> return Outcome.Failure(TalosFailure.TooManyTries)
            AuthResult.Closed -> return Outcome.Failure(TalosFailure.PromptClosed)
            is AuthResult.Unavailable -> return Outcome.Failure(TalosFailure.Unexpected(result.reason))
            is AuthResult.Failed -> return Outcome.Failure(TalosFailure.Unexpected(result.reason))
        }
        // A lock closes the prompt by cancelling this call; an answer that came in the same moment uses no key.
        currentCoroutineContext().ensureActive()
        try {
            keystoreAnswer { unlocked.doFinal(ByteArray(CHALLENGE_BYTES).also(random::nextBytes)) }
        } catch (_: GeneralSecurityException) {
            return Outcome.Failure(TalosFailure.Unexpected("the keystore did not accept the authentication"))
        }
        val proof = IssuedProof(purpose, timeSource.markNow())
        mutex.withLock { outstanding += proof }
        return Outcome.Success(proof)
    }

    override suspend fun redeem(proof: ReauthProof, purpose: ReauthPurpose): Boolean = mutex.withLock {
        val issued = outstanding.firstOrNull { it === proof } ?: return@withLock false
        outstanding.remove(issued)
        issued.purpose == purpose && issued.issuedAt.elapsedNow() <= validity
    }

    /** On lock: a proof must not outlive the session it was given in. */
    suspend fun revokeAll(): Unit = mutex.withLock { outstanding.clear() }

    companion object {
        val VALIDITY: Duration = 30.seconds
        private const val CHALLENGE_BYTES = 16
    }
}
