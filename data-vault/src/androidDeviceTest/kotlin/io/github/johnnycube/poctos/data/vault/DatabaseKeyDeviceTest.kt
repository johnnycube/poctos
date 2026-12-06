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
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** The database key unwraps without a prompt (owner decision) but only with hardware-backed keys. */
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
        val created = assertIs<DatabaseKeyStore.Result.Created>(DatabaseKeyStore(file, wrapping).obtain())
        val level = assertNotNull(wrapping.securityLevel())
        Log.i("poctos-vault-test", "database key security level: $level")
        val existing = assertIs<DatabaseKeyStore.Result.Existing>(DatabaseKeyStore(file, wrapping).obtain())
        assertContentEquals(created.key, existing.key)
    }
}
