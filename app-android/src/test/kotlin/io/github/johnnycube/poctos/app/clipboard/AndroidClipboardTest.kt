package io.github.johnnycube.poctos.app.clipboard

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.TransactionTooLargeException
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** The clipboard rules on Android's clipboard: the flags it gets, the marker it keeps, and Compose's own copies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class AndroidClipboardTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val system = application.getSystemService(ClipboardManager::class.java)
    private val port = AndroidClipboardPort(application)

    /** Throws what Android throws for a clip larger than the Binder buffer (Robolectric enforces no buffer). */
    private val refusing = AndroidClipboardPort(application) { _, _ ->
        throw RuntimeException(TransactionTooLargeException("data parcel size"))
    }

    private fun text(): CharSequence? = system.primaryClip?.getItemAt(0)?.text

    @Test
    fun aSensitiveClipCarriesTheFlagAndTheMarker() {
        port.put("password: hunter2", sensitive = true, marker = "m-1")
        val description = system.primaryClipDescription!!
        assertTrue(description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals(AndroidClipboardPort.LABEL, description.label)
        val read = port.marker() as ClipMarker.Readable
        assertEquals("m-1", read.marker)
        assertTrue(read.sensitive)
        assertEquals(Duration.ZERO, read.age)
    }

    /** A copy too large for the platform's transaction is refused, not a crash (pock8s's); the clip the user had stays. */
    @Test
    fun aClipThePlatformRefusesIsAnAnswerNotACrash() {
        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        assertFalse(refusing.put("FAKE-test-too-large", sensitive = true, marker = "m-9"))
        assertEquals("shopping list", text())
    }

    /** The app's port sets the clip and says so: the seam of the test above is the system's call in the app. */
    @Test
    fun aClipThePlatformTakesIsAnsweredWithTrue() {
        assertTrue(port.put("web-7d4b9", sensitive = false, marker = "m-8"))
        assertEquals("web-7d4b9", text())
    }

    /** A selection's copy goes the same way: refused, it ends without a crash and leaves the clipboard alone. */
    @Test
    fun composesOwnCopyThatThePlatformRefusesIsNoCrash() = runTest {
        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        val platform = RecordingClipboard()
        SensitiveComposeClipboard(platform, SensitiveClipboard(refusing, backgroundScope), application)
            .setClipEntry(ClipEntry(ClipData.newPlainText("", "FAKE-test-too-large")))
        assertEquals("shopping list", text())
        assertNull(platform.written, "nothing bypasses the sensitive path")
    }

    @Test
    fun aPlainClipHasNoSensitiveFlag() {
        port.put("web-7d4b9", sensitive = false, marker = "m-2")
        assertFalse(system.primaryClipDescription!!.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test
    fun anotherAppsClipHasNoMarker() {
        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        assertEquals(ClipMarker.Readable(null), port.marker())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.R])
    fun beforeAndroid13TheFlagUsesTheSameKey() {
        port.put("password: hunter2", sensitive = true, marker = "m-3")
        assertTrue(system.primaryClipDescription!!.extras!!.getBoolean(AndroidClipboardPort.LEGACY_EXTRA_IS_SENSITIVE))
    }

    @Test
    fun aLockClearsTheAppsSecretAndSparesALaterCopy() = runTest {
        val clipboard = SensitiveClipboard(port, backgroundScope)
        clipboard.copy("password: hunter2", sensitive = true)
        clipboard.onLock()
        assertFalse(system.hasPrimaryClip() && text() == "password: hunter2")

        clipboard.copy("token", sensitive = true)
        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        clipboard.onLock()
        assertEquals("shopping list", text())
    }

    /** Selected log lines and text copied out of a field: the app cannot tell what they hold. */
    @Test
    fun composesOwnCopiesAreSensitive() = runTest {
        val platform = RecordingClipboard()
        val compose = SensitiveComposeClipboard(platform, SensitiveClipboard(port, backgroundScope), application)
        compose.setClipEntry(ClipEntry(ClipData.newPlainText("", "2026-12-07 token=abc")))
        assertEquals("2026-12-07 token=abc", text())
        assertTrue(system.primaryClipDescription!!.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertNull(platform.written, "nothing bypasses the sensitive path")
    }

    /** The process that copied is gone (killed, swiped away); a new one finds its clip by the marker key. */
    private fun TestScope.copiedByAnEndedProcess(text: String, sensitive: Boolean) {
        val ended = CoroutineScope(backgroundScope.coroutineContext + Job())
        SensitiveClipboard(AndroidClipboardPort(application), ended).copy(text, sensitive)
        ended.cancel()
    }

    @Test
    fun aNewProcessClearsAnOldSensitiveClipOfAnEndedOneOnItsFirstFocus() = runTest {
        copiedByAnEndedProcess("password: hunter2", sensitive = true)
        ShadowSystemClock.advanceBy(61.seconds.toJavaDuration())

        SensitiveClipboard(AndroidClipboardPort(application), backgroundScope).onReadable()

        assertFalse(system.hasPrimaryClip() && text() == "password: hunter2")
    }

    @Test
    fun aYoungSensitiveClipOfAnEndedProcessRunsOutItsSixtySeconds() = runTest {
        copiedByAnEndedProcess("password: hunter2", sensitive = true)
        ShadowSystemClock.advanceBy(20.seconds.toJavaDuration())

        SensitiveClipboard(AndroidClipboardPort(application), backgroundScope).onReadable()
        assertEquals("password: hunter2", text())
        advanceTimeBy(39.seconds)
        runCurrent()
        assertEquals("password: hunter2", text())
        advanceTimeBy(1.seconds)
        runCurrent()
        assertFalse(system.hasPrimaryClip() && text() == "password: hunter2")
    }

    @Test
    fun aNewProcessLeavesPlainClipsAndOtherAppsClipsAlone() = runTest {
        copiedByAnEndedProcess("web-7d4b9", sensitive = false)
        ShadowSystemClock.advanceBy(61.seconds.toJavaDuration())
        SensitiveClipboard(AndroidClipboardPort(application), backgroundScope).onReadable()
        assertEquals("web-7d4b9", text())

        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        SensitiveClipboard(AndroidClipboardPort(application), backgroundScope).onReadable()
        assertEquals("shopping list", text())
    }

    private class RecordingClipboard : Clipboard {
        var written: ClipEntry? = null

        override suspend fun getClipEntry(): ClipEntry? = written

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            written = clipEntry
        }
    }
}
