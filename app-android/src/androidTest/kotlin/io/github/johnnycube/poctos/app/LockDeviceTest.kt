package io.github.johnnycube.poctos.app

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.app.platform.Storage
import io.github.johnnycube.poctos.data.vault.AuthPrompt
import io.github.johnnycube.poctos.data.vault.AuthResult
import io.github.johnnycube.poctos.data.vault.KeystoreCredentialVault
import io.github.johnnycube.poctos.data.vault.KeystoreWrappingKey
import io.github.johnnycube.poctos.data.vault.SoftwareKeyPolicy
import io.github.johnnycube.poctos.data.vault.UserAuthenticator
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import javax.crypto.Cipher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The app lock and the vault on an emulator with the PIN 1111 set
 * (`adb shell locksettings set-pin 1111`). The prompt is the real BiometricPrompt; the test types the PIN into the
 * system's credential screen.
 */
@RunWith(AndroidJUnit4::class)
class LockDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph get() = (context.applicationContext as PoctosApplication).graph

    /** Not a cluster's: the sweep after each unlock takes a cluster's key that has no row (`ClusterStore`). */
    private val token = VaultRef("device-test/talos-identity")

    @Before
    fun start() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        instrumentation.runOnMainSync { graph.appLock.lockNow() }
    }

    @After
    fun cleanUp() {
        // A prompt left open holds the vault until it is answered; dismiss it before touching the vault.
        if (device.hasObject(By.text(PROMPT_TITLE))) device.pressBack()
        runBlocking { withTimeoutOrNull(TIMEOUT) { graph.credentialVault.delete(token) } }
        device.pressHome()
    }

    @Test
    fun contentIsHiddenAfterTheBackgroundTimeout() {
        launchAndUnlock()

        // A short trip to the background keeps the app open.
        device.pressHome()
        Thread.sleep(5_000)
        launch()
        assertTrue(device.wait(Until.hasObject(content()), TIMEOUT), "content after a short background trip")
        assertEquals(LockState.Unlocked, graph.appLock.state.value)

        // Longer than the timeout: the content is gone when the app returns.
        device.pressHome()
        Thread.sleep(graph.appLock.backgroundTimeout.inWholeMilliseconds + 2_000)
        assertIs<LockState.Locked>(graph.appLock.state.value, "the background timer locked the app")
        assertEquals(VaultState.Locked, graph.credentialVault.state.value)
        launch()
        // The lock screen asks again by itself; behind the prompt and after dismissing it there is no content.
        assertTrue(device.wait(Until.hasObject(By.text(PROMPT_TITLE)), TIMEOUT), "the unlock prompt")
        assertFalse(device.hasObject(content()), "content visible after the background timeout")
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName).text(LOCK_TEXT)), TIMEOUT), "lock screen")
        assertFalse(device.hasObject(content()), "content visible after the background timeout")
    }

    @Test
    fun theVaultDecryptsOnlyAfterARealAuthentication() = runBlocking {
        launchAndUnlock()
        val vault = graph.credentialVault
        Log.i(TAG, "vault key security level: ${vault.securityLevel.value}")
        assertNotNull(vault.securityLevel.value)
        val identity = VaultSecret.TalosIdentity(certificatePem = "device-certificate", privateKeyPem = SecretValue("device-key"))
        assertEquals(Outcome.Success(Unit), vault.put(token, identity))
        assertEquals(Outcome.Success(identity), vault.get(token))

        instrumentation.runOnMainSync { graph.appLock.lockNow() }
        waitFor { vault.state.value == VaultState.Locked }
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(token))

        // The same file and the same Keystore key, opened by code that skips the prompt: nothing decrypts.
        val skipping = object : UserAuthenticator {
            override suspend fun authenticate(prompt: AuthPrompt, cipher: Cipher): AuthResult = AuthResult.Authenticated(cipher)
        }
        val softwareKeys = SoftwareKeyPolicy.allowWhenDebuggable(context)
        val bypass = KeystoreCredentialVault(
            file = Storage.vaultFile(context),
            vaultKey = KeystoreWrappingKey(context, KeystoreWrappingKey.VAULT_ALIAS, userAuthentication = true, softwareKeys),
            authenticator = skipping,
            unlockPrompt = AuthPrompt("bypass"),
            ioContext = Dispatchers.IO,
        )
        assertIs<Outcome.Failure>(bypass.unlock())
        assertEquals(VaultState.Locked, bypass.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), bypass.get(token))
    }

    private fun launch() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), TIMEOUT)
    }

    private fun launchAndUnlock() {
        launch()
        // The lock screen prompts by itself; with only a PIN enrolled the system shows its credential screen, which
        // takes key events whether it is a PIN pad (API 37) or a text field. With a fingerprint enrolled too, the prompt
        // first offers the fingerprint and a "Use PIN" button.
        assertTrue(device.wait(Until.hasObject(By.text(PROMPT_TITLE)), TIMEOUT), "the unlock prompt")
        assertFalse(device.hasObject(content()), "content behind the prompt")
        device.findObject(By.text(USE_PIN))?.let {
            it.click()
            device.waitForIdle()
            Thread.sleep(1_000)
        }
        shell("input text $PIN")
        shell("input keyevent KEYCODE_ENTER")
        waitFor { graph.appLock.state.value == LockState.Unlocked }
        assertTrue(device.wait(Until.hasObject(content()), TIMEOUT), "content after unlock")
    }

    /** The root of the shell, which the lock gate composes only while unlocked; its test tag is its resource id. */
    private fun content() = By.pkg(context.packageName).res(APP_CONTENT_TAG)

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "condition not met in time" }
            Thread.sleep(100)
        }
    }

    private fun shell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return FileInputStream(descriptor.fileDescriptor).use { it.readBytes().decodeToString() }.also { descriptor.close() }
    }

    private companion object {
        const val TAG = "poctos-lock-test"
        const val PIN = "1111"
        const val LOCK_TEXT = "poctos is locked"
        const val PROMPT_TITLE = "Unlock poctos"
        const val USE_PIN = "Use PIN"
        const val TIMEOUT = 15_000L
    }
}
