package io.github.johnnycube.poctos.domain.usecase.lock

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault

/**
 * Locks the app: on start, after 60 s in the background, on screen off. Sessions are closed first, which drops the
 * decrypted identities they hold, then the vault forgets its key material. No session opens again until [UnlockApp],
 * not even in the moment between the two steps.
 */
@Inject
class LockApp(
    private val sessions: ClusterSessions,
    private val vault: CredentialVault,
) {
    suspend operator fun invoke() {
        sessions.disposeAll()
        vault.lock()
    }
}
