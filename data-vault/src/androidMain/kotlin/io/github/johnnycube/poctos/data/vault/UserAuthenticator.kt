package io.github.johnnycube.poctos.data.vault

import javax.crypto.Cipher

/** Text of the system prompt. Supplied by the app, which owns the string resources. */
class AuthPrompt(val title: String, val subtitle: String? = null)

sealed interface AuthResult {
    /** The user authenticated and the platform released [cipher] for one operation. */
    class Authenticated(val cipher: Cipher) : AuthResult

    data object Cancelled : AuthResult

    /** The device has no PIN, pattern or password. */
    data object NoScreenLock : AuthResult

    /** No prompt could be shown: no foreground activity, no hardware. */
    data class Unavailable(val reason: String) : AuthResult

    /** The prompt ended in an error, for example a lockout after too many attempts. */
    data class Failed(val reason: String) : AuthResult
}

/**
 * Passes a Keystore cipher through the platform's strong biometric or device credential prompt. On a device this is
 * [BiometricPromptAuthenticator]; the vault never trusts the result alone, because the key itself refuses to work
 * until the platform saw a real authentication for exactly this operation.
 */
fun interface UserAuthenticator {
    suspend fun authenticate(prompt: AuthPrompt, cipher: Cipher): AuthResult
}
