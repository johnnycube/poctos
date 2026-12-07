package io.github.johnnycube.poctos.data.vault

import androidx.test.platform.app.InstrumentationRegistry
import java.io.FileInputStream

/**
 * Screen lock control for the instrumented tests through the shell (`locksettings`), which the instrumentation may
 * use. The emulator must have the PIN [PIN] set (`adb shell locksettings set-pin 1111`); tests that remove it put it
 * back.
 */
object DeviceLock {
    const val PIN: String = "1111"

    fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return FileInputStream(descriptor.fileDescriptor).use { it.readBytes().decodeToString() }.also { descriptor.close() }
    }

    fun removePin() {
        shell("locksettings clear --old $PIN")
    }

    fun setPin() {
        shell("locksettings set-pin $PIN")
    }

    /** Changes the PIN from [from] to [to] without removing the screen lock in between; [isPin] tells whether it worked. */
    fun changePin(from: String, to: String) {
        shell("locksettings set-pin --old $from $to")
    }

    /**
     * Whether [pin] is the current PIN. `locksettings` reports a wrong credential only in its output, not in an exit
     * code the instrumentation sees, so the success line is what counts.
     */
    fun isPin(pin: String): Boolean = shell("locksettings verify --old $pin").contains("verified successfully")

    /** Keys with `setUnlockedDeviceRequired` only work on an unlocked device; wake it and dismiss the keyguard. */
    fun ensureUnlocked() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
    }
}
