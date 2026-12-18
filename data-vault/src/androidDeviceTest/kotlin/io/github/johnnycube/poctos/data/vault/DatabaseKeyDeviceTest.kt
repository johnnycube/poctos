package io.github.johnnycube.poctos.data.vault

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.fail

/** The database key unwraps without a prompt but only with hardware-backed keys. */
@RunWith(AndroidJUnit4::class)
class DatabaseKeyDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val wrapping = KeystoreWrappingKey(context, "poctos.test.database", userAuthentication = false, DeviceKeys.policy(context))
    private val file = context.noBackupFilesDir.resolve("test-database.key")

    @Before
    fun start() {
        DeviceLock.ensureUnlocked()
        cleanUp()
    }

    @After
    fun cleanUp() {
        wrapping.delete()
        file.delete()
    }

    @Test
    fun theDatabaseKeyIsCreatedOnceAndUnwrappedWithoutAPrompt() {
        val created = DatabaseKeyStore(file, wrapping).obtain {}
        val level = assertNotNull(wrapping.securityLevel())
        Log.i("poctos-vault-test", "database key security level: $level")
        assertContentEquals(created, DatabaseKeyStore(file, wrapping).obtain { fail("the key was there") })
    }

    /** A key that the Keystore lost: proven, said before the new one is written, and replaced once. */
    @Test
    fun aMissingKeystoreKeyIsALoss() {
        val lost = DatabaseKeyStore(file, wrapping).obtain {}
        wrapping.delete()
        val said = mutableListOf<Boolean>()
        val created = DatabaseKeyStore(file, wrapping).obtain { said += it }
        assertEquals(listOf(true), said)
        assertFalse(lost.contentEquals(created))
        assertContentEquals(created, DatabaseKeyStore(file, wrapping).obtain { fail("the key was there") })
    }
}
