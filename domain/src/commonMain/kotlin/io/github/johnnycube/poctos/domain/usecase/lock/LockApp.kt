package io.github.johnnycube.poctos.domain.usecase.lock

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.CredentialVault

/**
 * Locks the app: after 60 s in the background, on screen off and device lock. First the screens' work stops
 * ([WhileUnlocked]): every call in flight is cancelled, and no answer reaches a screen any more. Then the sessions
 * close, which closes their connections and lets go of the clients, the only holders of the decrypted keys; then the
 * vault wipes its key material. No session opens again until [UnlockApp], not even in the moment between the steps.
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
