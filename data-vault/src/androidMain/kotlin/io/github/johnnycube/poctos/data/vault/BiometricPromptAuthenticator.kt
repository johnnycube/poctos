package io.github.johnnycube.poctos.data.vault

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import javax.crypto.Cipher
import kotlin.coroutines.resume

/**
 * The resumed activity that can host a prompt. BiometricPrompt needs a `FragmentActivity`; the vault is app-scoped and
 * must not hold one, so it asks this tracker at the moment it prompts. Register it once in `Application.onCreate`.
 */
class ForegroundActivities : Application.ActivityLifecycleCallbacks {
    private var resumed: WeakReference<FragmentActivity>? = null

    fun current(): FragmentActivity? = resumed?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    override fun onActivityResumed(activity: Activity) {
        if (activity is FragmentActivity) resumed = WeakReference(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumed?.get() === activity) resumed = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}

/**
 * [UserAuthenticator] on androidx BiometricPrompt with a `CryptoObject`: strong biometrics or the device credential,
 * never weak biometrics. The cipher that comes back is the one the Keystore unlocked for
 * a single operation; there is no path that reports success without it.
 */
class BiometricPromptAuthenticator(private val activities: ForegroundActivities) : UserAuthenticator {
    override suspend fun authenticate(prompt: AuthPrompt, cipher: Cipher): AuthResult = withContext(Dispatchers.Main.immediate) {
        val activity = activities.current() ?: return@withContext AuthResult.Closed
        suspendCancellableCoroutine<AuthResult> { continuation ->
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val unlocked = result.cryptoObject?.cipher
                    val outcome = unlocked?.let(AuthResult::Authenticated) ?: AuthResult.Failed("no cipher after authentication")
                    if (continuation.isActive) continuation.resume(outcome)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resume(errorResult(errorCode, errString.toString()))
                }

                // A rejected finger keeps the prompt open; the user tries again or cancels.
                override fun onAuthenticationFailed() = Unit
            }
            val biometricPrompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(prompt.title)
                .apply { prompt.subtitle?.let(::setSubtitle) }
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .build()
            biometricPrompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            continuation.invokeOnCancellation { biometricPrompt.cancelAuthentication() }
        }
    }

    internal companion object {
        fun errorResult(code: Int, message: String): AuthResult = when (code) {
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
            // Android took the prompt away, for a call or the phone's own lock screen.
            BiometricPrompt.ERROR_CANCELED,
            -> AuthResult.Cancelled
            BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> AuthResult.TooManyTries
            BiometricPrompt.ERROR_TIMEOUT -> AuthResult.Closed
            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> AuthResult.NoScreenLock
            BiometricPrompt.ERROR_HW_NOT_PRESENT,
            BiometricPrompt.ERROR_HW_UNAVAILABLE,
            BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED,
            -> AuthResult.Unavailable(message)
            else -> AuthResult.Failed(message)
        }
    }
}
