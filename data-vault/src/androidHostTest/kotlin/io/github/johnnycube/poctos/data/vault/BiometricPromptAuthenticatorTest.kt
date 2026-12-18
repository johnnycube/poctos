package io.github.johnnycube.poctos.data.vault

import androidx.biometric.BiometricPrompt
import org.junit.Test
import kotlin.test.assertEquals

class BiometricPromptAuthenticatorTest {
    /** The lock screen offers the reset after Unavailable and Failed alone. */
    @Test
    fun `what says nothing about the key is told apart from an error`() {
        mapOf(
            BiometricPrompt.ERROR_USER_CANCELED to AuthResult.Cancelled,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON to AuthResult.Cancelled,
            BiometricPrompt.ERROR_CANCELED to AuthResult.Cancelled,
            BiometricPrompt.ERROR_TIMEOUT to AuthResult.Closed,
            BiometricPrompt.ERROR_LOCKOUT to AuthResult.TooManyTries,
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT to AuthResult.TooManyTries,
            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL to AuthResult.NoScreenLock,
            BiometricPrompt.ERROR_HW_UNAVAILABLE to AuthResult.Unavailable("why"),
            BiometricPrompt.ERROR_UNABLE_TO_PROCESS to AuthResult.Failed("why"),
            BiometricPrompt.ERROR_VENDOR to AuthResult.Failed("why"),
        ).forEach { (code, result) -> assertEquals(result, BiometricPromptAuthenticator.errorResult(code, "why"), "$code") }
    }
}
