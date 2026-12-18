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

    /** Android takes no more tries, for a while or until the phone was unlocked with its PIN, pattern or password. */
    data object TooManyTries : AuthResult

    /** The prompt ran out of time, or there was no screen of the app to show it on. */
    data object Closed : AuthResult

    /** The phone's hardware for the prompt does not work. */
    data class Unavailable(val reason: String) : AuthResult

    /** The prompt ended in another error. */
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
