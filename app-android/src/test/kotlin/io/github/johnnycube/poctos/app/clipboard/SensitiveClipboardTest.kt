package io.github.johnnycube.poctos.app.clipboard

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The clipboard rules on a fake clipboard and the test's clock. The Android side: `AndroidClipboardTest`. */
class SensitiveClipboardTest {
    /** A clipboard that remembers the flags of the last clip, counts clears, and can be hidden as Android hides it. */
    private class FakeClipboard : ClipboardPort {
        data class Clip(val text: String, val sensitive: Boolean, val marker: String?)

        var clip: Clip? = null
        var readable = true

        /** How long ago the current clip was copied, as the platform's clock says. */
        var age: Duration? = null
        var clears = 0

        override fun put(text: CharSequence, sensitive: Boolean, marker: String) {
            clip = Clip(text.toString(), sensitive, marker)
        }

        /** Another app copies: no marker of ours. */
        fun copiedElsewhere(text: String) {
            clip = Clip(text, sensitive = false, marker = null)
        }

        override fun marker(): ClipMarker = when {
            !readable -> ClipMarker.Unreadable
            else -> ClipMarker.Readable(clip?.marker, sensitive = clip?.sensitive == true, age = clip?.let { age })
        }

        override fun clear() {
            clears++
            clip = null
        }
    }

    private val port = FakeClipboard()
    private var markers = 0

    private fun TestScope.clipboard() = SensitiveClipboard(port, backgroundScope, newMarker = { "marker-${++markers}" })

    @Test
    fun aSensitiveCopyIsFlaggedAndAPlainOneIsNot() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        assertEquals(FakeClipboard.Clip("password: hunter2", sensitive = true, marker = "marker-1"), port.clip)
        clipboard.copy("web-7d4b9", sensitive = false)
        assertEquals(false, port.clip?.sensitive)
    }

    @Test
    fun everyCopyLosesTheControlCharactersATerminalActsOn() = runTest {
        val clipboard = clipboard()
        clipboard.copy("\u001B[31mERROR\u001B[0m token=abc\r\n", sensitive = true)
        assertEquals("[31mERROR[0m token=abc\n", port.clip?.text)
        clipboard.copy("talosctl dmesg\u001B]0;x\u0007", sensitive = false)
        assertEquals("talosctl dmesg]0;x", port.clip?.text)
    }

    @Test
    fun aSensitiveCopyIsClearedAfterSixtySeconds() = runTest {
        clipboard().copy("password: hunter2", sensitive = true)
        advanceTimeBy(59.seconds)
        runCurrent()
        assertEquals("password: hunter2", port.clip?.text)
        advanceTimeBy(1.seconds)
        runCurrent()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    @Test
    fun aSensitiveCopyIsClearedOnLock() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        clipboard.onLock()
        assertNull(port.clip)
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(1, port.clears, "the timer of a clip that is gone clears nothing")
    }

    @Test
    fun whatTheUserCopiedElsewhereSinceIsNeverCleared() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        port.copiedElsewhere("shopping list")
        clipboard.onLock()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.clears)
    }

    @Test
    fun theSameTextCopiedElsewhereIsNotTheAppsClip() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        port.copiedElsewhere("password: hunter2")
        clipboard.onLock()
        assertEquals("password: hunter2", port.clip?.text)
    }

    @Test
    fun aPlainCopyIsNeverCleared() = runTest {
        val clipboard = clipboard()
        clipboard.copy("web-7d4b9", sensitive = false)
        advanceTimeBy(60.seconds)
        runCurrent()
        clipboard.onLock()
        assertEquals("web-7d4b9", port.clip?.text)
        assertEquals(0, port.clears)
    }

    @Test
    fun aLaterPlainCopyOfTheAppEndsTheTimerOfTheSensitiveOne() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        advanceTimeBy(30.seconds)
        clipboard.copy("web-7d4b9", sensitive = false)
        advanceTimeBy(60.seconds)
        runCurrent()
        clipboard.onLock()
        assertEquals("web-7d4b9", port.clip?.text)
    }

    @Test
    fun aSecondSensitiveCopyStartsItsOwnSixtySeconds() = runTest {
        val clipboard = clipboard()
        clipboard.copy("first", sensitive = true)
        advanceTimeBy(40.seconds)
        clipboard.copy("second", sensitive = true)
        advanceTimeBy(40.seconds)
        runCurrent()
        assertEquals("second", port.clip?.text)
        advanceTimeBy(20.seconds)
        runCurrent()
        assertNull(port.clip)
    }

    /** Android hides the clipboard from an app without focus; clearing blindly could wipe another app's copy. */
    @Test
    fun aClearTheAppCannotCheckWaitsUntilItCanRead() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        port.readable = false
        clipboard.onLock()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals("password: hunter2", port.clip?.text)

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
    }

    @Test
    fun aWaitingClearSparesWhatTheUserCopiedInTheMeantime() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        port.readable = false
        advanceTimeBy(60.seconds)
        runCurrent()
        port.copiedElsewhere("shopping list")
        port.readable = true
        clipboard.onReadable()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.clears)
    }

    @Test
    fun focusAloneClearsNothingBeforeTheTimeIsUp() = runTest {
        val clipboard = clipboard()
        clipboard.copy("password: hunter2", sensitive = true)
        clipboard.onReadable()
        assertEquals("password: hunter2", port.clip?.text)
    }

    /** A clip of an ended process: our key, the sensitive flag and its age, but no marker this process knows. */
    @Test
    fun theFirstFocusOfANewProcessAdoptsASensitiveClipOfAnEndedOne() = runTest {
        port.clip = FakeClipboard.Clip("password: hunter2", sensitive = true, marker = "old-process")
        port.age = 45.seconds
        val clipboard = clipboard()
        clipboard.onReadable()
        assertEquals("password: hunter2", port.clip?.text)
        advanceTimeBy(15.seconds)
        runCurrent()
        assertNull(port.clip)
    }

    @Test
    fun anOrphanThatCannotBeReadYetIsAdoptedAtTheNextFocus() = runTest {
        port.clip = FakeClipboard.Clip("password: hunter2", sensitive = true, marker = "old-process")
        port.age = 90.seconds
        port.readable = false
        val clipboard = clipboard()
        clipboard.onReadable()
        assertEquals("password: hunter2", port.clip?.text)
        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
    }
}

