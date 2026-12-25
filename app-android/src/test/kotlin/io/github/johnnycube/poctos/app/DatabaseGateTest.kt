package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.cash.sqldelight.db.SqlDriver
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.platform.KeyedDatabase
import io.github.johnnycube.poctos.app.platform.KeyedDatabaseFiles
import io.github.johnnycube.poctos.data.db.SqlLocalDatabase
import io.github.johnnycube.poctos.data.vault.DatabaseKeyStore
import io.github.johnnycube.poctos.data.vault.InsecureKeystoreException
import io.github.johnnycube.poctos.data.vault.StorageUnavailableException
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.feature.shell.ShellTags
import io.github.johnnycube.poctos.feature.shell.database.DatabaseTags
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The whole app on a database that does not open. An error there ended the app, at every start, behind every unlock, with
 * no way to the reset. Now each is a screen, and the way out of it works.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = BrokenStorageApplication::class)
class DatabaseGateTest {
    private val app = ApplicationProvider.getApplicationContext<BrokenStorageApplication>()
    private val lock = app.graph.appLock

    init {
        shadowOf(app as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun unlock() {
        compose.waitForIdle()
        compose.runOnUiThread { lock.unlock() }
        settle()
        assertTrue(lock.unlocked)
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    @Test
    fun `a database that opens shows the app, and stays open over a lock`() {
        unlock()
        assertTrue(shown(ShellTags.ROOT))
        compose.runOnUiThread { lock.lockNow() }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        app.database.error = IllegalStateException("opened a second time")
        unlock()
        assertTrue(shown(ShellTags.ROOT))
    }

    @Test
    fun `a Keystore without an answer offers only the next try, and that works`() {
        app.key.errors += StorageUnavailableException("no answer")
        unlock()
        assertTrue(shown(DatabaseTags.TRY_AGAIN))
        assertFalse(shown(DatabaseTags.START_OVER))
        assertFalse(shown(ShellTags.ROOT))
        tap(DatabaseTags.TRY_AGAIN)
        assertTrue(shown(ShellTags.ROOT))
        assertEquals(0, app.database.deletes)
    }

    /** The app's own keys are in software here too, so only the error plays the phone. */
    @Test
    fun `a device with software keys only offers neither another try nor to start over`() {
        app.key.errors += InsecureKeystoreException("software")
        unlock()
        compose.onNodeWithText("so it cannot run here", substring = true).assertExists()
        assertFalse(shown(DatabaseTags.TRY_AGAIN))
        assertFalse(shown(DatabaseTags.START_OVER))
        compose.runOnUiThread { lock.startOver() }
        settle()
        assertEquals(0, app.database.deletes)
        assertTrue(shown(DatabaseTags.SCREEN))
    }

    @Test
    fun `an unlock tries again by itself`() {
        app.key.errors += StorageUnavailableException("no answer")
        unlock()
        assertFalse(shown(ShellTags.ROOT))
        compose.runOnUiThread { lock.lockNow() }
        settle()
        unlock()
        assertTrue(shown(ShellTags.ROOT))
    }

    /** SQLCipher throws the first two, a step of a migration the last. */
    @Test
    fun `a wrong key, a damaged file and a failing migration are a screen, at every start`() {
        listOf("file is not a database", "database disk image is malformed", "no such column").forEach { message ->
            app.database.error = IllegalStateException(message)
            unlock()
            repeat(3) {
                tap(DatabaseTags.TRY_AGAIN)
                assertTrue(shown(DatabaseTags.START_OVER), message)
                assertFalse(shown(ShellTags.ROOT), message)
            }
            compose.runOnUiThread { lock.lockNow() }
            settle()
        }
        assertEquals(0, app.database.deletes)
    }

    @Test
    fun `starting over asks, survives a turn, and ends on an empty app`() {
        app.database.error = IllegalStateException("file is not a database")
        unlock()
        tap(DatabaseTags.START_OVER)
        assertTrue(shown(DatabaseTags.CONFIRM_START_OVER))
        back()
        assertFalse(shown(DatabaseTags.CONFIRM_START_OVER))
        assertTrue(shown(DatabaseTags.TRY_AGAIN))
        assertEquals(0, app.database.deletes)

        tap(DatabaseTags.START_OVER)
        compose.activityRule.scenario.recreate()
        settle()
        assertTrue(shown(DatabaseTags.CONFIRM_START_OVER))
        tap(DatabaseTags.CONFIRM_START_OVER)
        assertEquals(1, app.database.deletes)
        assertTrue(lock.unlocked, "the reset asked for the unlock itself")
        assertTrue(shown(ShellTags.ROOT))
        assertFalse(shown(HomeTags.LIST_LOST), "the user asked for it")
    }

    /** As Android brings a screen back after it ended the process: what was saved is there, and the database is closed. */
    @Test
    fun `a restored question does not stand over a new try`() {
        app.database.error = IllegalStateException("file is not a database")
        unlock()
        tap(DatabaseTags.START_OVER)
        assertTrue(shown(DatabaseTags.CONFIRM_START_OVER))
        app.database.error = null
        app.restartStorage()
        compose.activityRule.scenario.recreate()
        settle()
        assertFalse(shown(DatabaseTags.CONFIRM_START_OVER))
        assertTrue(shown(ShellTags.ROOT), "the next try opened it")
        compose.runOnUiThread { lock.startOver() }
        settle()
        assertTrue(lock.unlocked)
        assertEquals(0, app.database.deletes)
    }

    /** Leaving the app saves the screen while it is unlocked; the lock comes, and Android makes the screen anew behind it. */
    @Test
    fun `an unlock tries again also when the screen was made anew behind the lock`() {
        app.database.error = IllegalStateException("file is not a database")
        unlock()
        tap(DatabaseTags.START_OVER)
        val lockOnceSaved = object : Application.ActivityLifecycleCallbacks by NoCallbacks {
            override fun onActivityPostSaveInstanceState(activity: Activity, outState: Bundle) = lock.lockNow()
        }
        app.registerActivityLifecycleCallbacks(lockOnceSaved)
        compose.activityRule.scenario.recreate()
        app.unregisterActivityLifecycleCallbacks(lockOnceSaved)
        settle()
        assertTrue(shown(LockTags.SCREEN))
        val tries = app.database.tries
        unlock()
        assertEquals(tries + 1, app.database.tries)
        assertTrue(shown(DatabaseTags.START_OVER))
        assertFalse(shown(DatabaseTags.CONFIRM_START_OVER), "a new try takes the question away")
    }

    @Test
    fun `a try that begins takes the question away for good`() {
        app.database.error = IllegalStateException("file is not a database")
        unlock()
        tap(DatabaseTags.START_OVER)
        compose.runOnUiThread { runBlocking { app.graph.localDatabase.open() } }
        settle()
        val tries = app.database.tries
        assertTrue(shown(DatabaseTags.START_OVER))
        compose.activityRule.scenario.recreate()
        settle()
        assertEquals(tries, app.database.tries, "a turn is no new try")
        assertEquals(0, app.database.deletes)
    }

    @Test
    fun `after a loss the screen does not say that nothing was deleted`() {
        runBlocking { app.graph.localDatabase.open() }
        app.key.delete()
        app.restartStorage()
        app.key.failingCreates = 1
        unlock()
        assertTrue(shown(DatabaseTags.TRY_AGAIN))
        assertEquals(1, app.database.deletes)
        compose.onNodeWithText("This error deleted nothing.").assertDoesNotExist()
        compose.onNodeWithText("Your cluster list was lost", substring = true).assertExists()
        tap(DatabaseTags.TRY_AGAIN)
        assertTrue(shown(HomeTags.LIST_LOST))
    }

    @Test
    fun `a lost key is said on Home once`() {
        runBlocking { app.graph.localDatabase.open() }
        app.key.delete()
        app.restartStorage()
        unlock()
        assertTrue(shown(HomeTags.LIST_LOST))
        tap(HomeTags.LIST_LOST_OK)
        assertFalse(shown(HomeTags.LIST_LOST))
        app.restartStorage()
        runBlocking { app.graph.localDatabase.open() }
        assertFalse(app.graph.localDatabase.listLost.value)
    }
}

private object NoCallbacks : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** The app's own graph, whose Keystore Robolectric has not: the error is a state and not a crash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class DatabaseWithoutKeystoreTest {
    @Test
    fun `the graph's database reports that the Keystore is missing and deletes nothing`() = runBlocking {
        val graph = createGraphFactory<AppGraph.Factory>().create(ApplicationProvider.getApplicationContext<Application>())
        repeat(2) {
            graph.localDatabase.open()
            assertIs<DatabaseState.Failed>(graph.localDatabase.state.value)
        }
        assertFalse(graph.localDatabase.listLost.value)
    }
}

/** The demo app on a database whose key and file fail as a test wants. */
class BrokenStorageApplication : PoctosApplication() {
    val key = SoftwareDatabaseKey()
    val database = FailingDatabase()
    private var opened: SqlLocalDatabase? = null
    private val local get() = opened ?: storage().also { opened = it }

    class FailingDatabase : KeyedDatabase {
        /** Thrown by every opening until the database is deleted. */
        var error: Exception? = null
        var deletes = 0
        var tries = 0
        private var made = false

        override fun open(key: ByteArray): SqlDriver {
            tries++
            error?.let { throw it }
            made = true
            return EmptySqlDriver
        }

        override fun exists(): Boolean = made

        override fun delete() {
            deletes++
            made = false
            error = null
        }

        override fun mayPass(error: Throwable): Boolean = false
    }

    private val delegate = object : io.github.johnnycube.poctos.domain.port.LocalDatabase {
        override val state get() = local.state
        override val listLost get() = local.listLost

        override suspend fun open() = local.open()

        override suspend fun acknowledgeLoss() = local.acknowledgeLoss()

        override suspend fun delete() = local.delete()
    }

    override val graph: DemoGraph by lazy { DemoGraph(createGraphFactory<AppGraph.Factory>().create(this), delegate) }

    /** As after the end of the process: the files stay, what was open is gone. */
    fun restartStorage() {
        opened = null
    }

    private fun storage() = SqlLocalDatabase(
        KeyedDatabaseFiles(
            DatabaseKeyStore(noBackupFilesDir.resolve("database.key"), key),
            noBackupFilesDir.resolve("cluster-list-lost"),
            database,
        ),
        EmptyCoroutineContext,
    )
}
