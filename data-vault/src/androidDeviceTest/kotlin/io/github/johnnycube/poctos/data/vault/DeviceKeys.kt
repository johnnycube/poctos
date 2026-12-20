package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The emulator's KeyMint reports `SECURITY_LEVEL_SOFTWARE`. The tests run with the debug allowance so that they can
 * check authentication binding there too, and check separately that the default policy refuses such keys.
 */
internal object DeviceKeys {
    fun policy(context: Context): SoftwareKeyPolicy = SoftwareKeyPolicy.allowWhenDebuggable(context).also {
        assertTrue(it.allowed, "the test APK is debuggable")
    }

    /** True on devices without a TEE KeyMint, which in practice means emulators. */
    fun softwareOnly(context: Context): Boolean =
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE) || (isEmulator() && probeIsSoftware(context))

    fun assertMatchesHardware(level: KeySecurityLevel, info: KeyInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val expected = when (level) {
                KeySecurityLevel.STRONGBOX -> KeyProperties.SECURITY_LEVEL_STRONGBOX
                KeySecurityLevel.TRUSTED_ENVIRONMENT -> KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT
                KeySecurityLevel.UNKNOWN_SECURE -> KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE
                KeySecurityLevel.SOFTWARE -> KeyProperties.SECURITY_LEVEL_SOFTWARE
            }
            assertEquals(expected, info.securityLevel)
        }
    }

    private fun isEmulator(): Boolean = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")

    private fun probeIsSoftware(context: Context): Boolean {
        val probe = KeystoreWrappingKey(context, "poctos.test.probe", userAuthentication = false, policy(context))
        return try {
            probe.createCipher()
            probe.securityLevel() == KeySecurityLevel.SOFTWARE
        } finally {
            probe.delete()
        }
    }
}
