package io.github.johnnycube.poctos.app.clipboard

import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.AbstractLongTimeSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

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

    /**
     * The device's elapsed realtime: it moves with the test's scheduler, which runs the timer, and on by [frozen] alone, as
     * while Android froze the app in the background or the device slept, when the timer's uptime stands still.
     */
    private class DeviceClock(private val scheduler: TestCoroutineScheduler) : AbstractLongTimeSource(DurationUnit.MILLISECONDS) {
        var frozen = Duration.ZERO

        override fun read(): Long = scheduler.currentTime + frozen.inWholeMilliseconds
    }

    private val port = FakeClipboard()
    private var markers = 0
    private lateinit var clock: DeviceClock

    private fun TestScope.clipboard(): SensitiveClipboard {
        clock = DeviceClock(testScheduler)
        return SensitiveClipboard(port, backgroundScope, clock, newMarker = { "marker-${++markers}" })
    }

    private fun TestScope.elapse(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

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

    /** S1 (iii): a lock while another window has focus is remembered, and the next focus clears, before the 60 seconds. */
    @Test
    fun aClearRefusedAtTheLockRunsAtTheNextFocus() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onLock()
        elapse(10.seconds)
        assertEquals("FAKE-test-value", port.clip?.text)

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    /** S1 (ii): the mark passes while the app cannot read, and focus comes back while it is locked: cleared at that focus. */
    @Test
    fun theMarkPassesWhileUnreadableAndFocusReturnsWhileLocked() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        elapse(30.seconds)
        clipboard.onLock()
        elapse(40.seconds)
        assertEquals("FAKE-test-value", port.clip?.text, "Android refused the clear at the lock and at the mark")

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    /**
     * S1 (ii), pock8s's device walk: Android froze the app in the background, so its timer did not run at the mark. The
     * first focus after it clears at once, and the late timer clears nothing more.
     */
    @Test
    fun theMarkPassesWhileFrozenAndTheFirstFocusClearsBeforeTheLateTimer() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clock.frozen = 102.seconds

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip, "cleared at the focus, not when the late timer runs")
        elapse(60.seconds)
        assertEquals(1, port.clears)
    }

    /** A focus at which the clipboard still cannot be read keeps the clear due, for the next one. */
    @Test
    fun aFocusThatStillCannotReadKeepsTheClearDue() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clock.frozen = 70.seconds
        clipboard.onReadable()
        assertEquals("FAKE-test-value", port.clip?.text)

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
    }

    /** S1 (iv): what another app copied while poctos was frozen stays, at the focus and when the late timer runs. */
    @Test
    fun anotherAppsClipIsLeftAloneWhenTheMarkPassesWhileFrozen() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clock.frozen = 70.seconds
        port.copiedElsewhere("shopping list")

        port.readable = true
        clipboard.onReadable()
        elapse(60.seconds)
        clipboard.onLock()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.clears)
    }

    /** S1 (i): focus back before the mark clears nothing early; the mark clears in focus. */
    @Test
    fun focusReturnsBeforeTheMarkThenTheMarkClears() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        elapse(30.seconds)
        port.readable = true
        clipboard.onReadable()
        assertEquals("FAKE-test-value", port.clip?.text, "not before the mark")
        elapse(29.seconds)
        clipboard.onReadable()
        assertEquals("FAKE-test-value", port.clip?.text)
        elapse(1.seconds)
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    /**
     * The timer's delay counts uptime, which stops while the device sleeps. Focus back before the mark starts it again
     * with the time left on elapsed realtime: cleared at 60 seconds after the copy, not 50 seconds later.
     */
    @Test
    fun aSleepBeforeTheMarkDoesNotPutTheClearOff() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        clock.frozen = 50.seconds
        clipboard.onReadable()
        assertEquals("FAKE-test-value", port.clip?.text, "not before the mark")
        elapse(9.seconds)
        assertEquals("FAKE-test-value", port.clip?.text)
        elapse(1.seconds)
        assertNull(port.clip, "cleared at 60 seconds elapsed")
        elapse(60.seconds)
        assertEquals(1, port.clears)
    }
}
