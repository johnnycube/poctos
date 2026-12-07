package io.github.johnnycube.poctos.domain.usecase.lock

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault

/**
 * Unlocks the app. Unlocking means the vault key was used through the platform prompt, so the lock screen and the vault
 * can never disagree about whether the user authenticated. Only then may sessions open again; resuming them tells every
 * screen that waited behind the lock to load again, so nothing needs a retry after an unlock. [stillWanted] is asked
 * after the prompt: a lock that came while the prompt was up has overtaken the unlock, and the sessions stay closed.
 */
@Inject
class UnlockApp(
    private val vault: CredentialVault,
    private val sessions: ClusterSessions,
) {
    suspend operator fun invoke(stillWanted: () -> Boolean = { true }): Outcome<Unit> =
        vault.unlock().also { if (it is Outcome.Success && stillWanted()) sessions.resume() }
}
