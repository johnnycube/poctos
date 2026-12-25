package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app lock runs `UnlockApp`; the lock screen turns its failure into the message the user can act on. */
class LockFailureTest {
    @Test
    fun `each failure has its own message`() {
        val cases = mapOf(
            TalosFailure.AuthenticationCancelled to LockFailure.CANCELLED,
            TalosFailure.VaultKeyInvalidated to LockFailure.KEY_INVALIDATED,
            TalosFailure.NoScreenLock to LockFailure.NO_SCREEN_LOCK,
            TalosFailure.TooManyTries to LockFailure.TOO_MANY_TRIES,
            TalosFailure.PromptClosed to LockFailure.PROMPT_CLOSED,
            TalosFailure.SoftwareKeysOnly to LockFailure.SOFTWARE_KEYS,
            TalosFailure.VaultFileUnavailable to LockFailure.FILE_UNAVAILABLE,
            TalosFailure.VaultDamaged to LockFailure.DAMAGED,
            TalosFailure.ResetIncomplete to LockFailure.RESET_INCOMPLETE,
            TalosFailure.KeystoreUnavailable to LockFailure.FAILED,
            TalosFailure.Unexpected("hardware") to LockFailure.FAILED,
            TalosFailure.VaultLocked to LockFailure.FAILED,
        )
        cases.forEach { (failure, expected) -> assertEquals(expected, LockFailure.of(failure), "$failure") }
    }
}
