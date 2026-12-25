package io.github.johnnycube.poctos.domain.write

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome

/** What the user authenticated for. A proof is good for exactly one purpose, so it cannot be used for another. */
sealed interface ReauthPurpose {
    data class OpenWriteWindow(val cluster: ClusterId) : ReauthPurpose
}

/**
 * Evidence that the user just passed a strong biometric or device credential prompt. Anyone can implement the
 * interface, so the type proves nothing: a proof counts only when the [ReauthProofVerifier] that issued it redeems it.
 */
interface ReauthProof {
    val purpose: ReauthPurpose
}

/**
 * Implemented by the platform's prompt adapter, the only issuer of proofs. [redeem] is true only for a proof it issued
 * after a successful strong biometric or device credential prompt, for exactly [purpose], within the last 30 seconds on
 * a monotonic clock, and only the first time.
 */
fun interface ReauthProofVerifier {
    suspend fun redeem(proof: ReauthProof, purpose: ReauthPurpose): Boolean
}

/** Shows the platform's prompt for [purpose]. Fails with `AuthenticationCancelled` when the user dismisses it. */
fun interface ReauthPrompt {
    suspend fun authenticate(purpose: ReauthPurpose): Outcome<ReauthProof>
}

/**
 * Opens a write window: the only way to open one. Call it right after the prompt: if the app locked or went to the
 * background meanwhile, or the cluster is not stored any more, the window stays closed ([Result.Interrupted]), however good the
 * proof. The proof is checked by the window's own verifier, fixed when the app's graph built the window: no caller hands in another.
 */
@Inject
class OpenWriteWindow private constructor(private val window: WriteWindow) {
    sealed interface Result {
        data class Opened(val window: OpenWindow) : Result

        /** The proof was forged, used, stale or for another purpose. */
        data object ProofRejected : Result

        /** The app locked or went to the background while the proof was checked, or the cluster was removed. */
        data object Interrupted : Result
    }

    suspend operator fun invoke(cluster: ClusterId, proof: ReauthProof, epoch: Long = window.lockEpoch): Result {
        if (!window.redeems(proof, ReauthPurpose.OpenWriteWindow(cluster))) return Result.ProofRejected
        val opened = window.open(cluster, epoch) ?: return Result.Interrupted
        // Asked after the opening: a removal that deletes the row later than this closes the window itself, as its last step.
        var stored = false
        try {
            stored = window.knows(cluster)
        } finally {
            if (!stored) window.close(cluster)
        }
        return if (stored) Result.Opened(opened) else Result.Interrupted
    }

    companion object {
        /** The opener of a window of a second write authority, for `domain-testing`'s `TestWriteAuthority` only. */
        @SecondWriteAuthority
        fun forTests(window: WriteWindow): OpenWriteWindow = OpenWriteWindow(window)
    }
}
