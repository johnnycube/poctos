package io.github.johnnycube.poctos.app.clipboard

import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

        /** The platform refuses the next clips, as Android does for one too large for its transaction. */
        var refuses = false

        override fun put(text: CharSequence, sensitive: Boolean, marker: String): Boolean {
            if (refuses) return false
            clip = Clip(text.toString(), sensitive, marker)
            return true
        }

        /** Another app copies: no marker of ours. */
        fun copiedElsewhere(text: String) {
            clip = Clip(text, sensitive = false, marker = null)
            listeners.forEach { it() }
        }

        private val listeners = mutableListOf<() -> Unit>()

        override fun onChanged(listener: () -> Unit) {
            listeners += listener
        }

        override fun marker(): ClipMarker = when {
            !readable -> ClipMarker.Unreadable
            else -> ClipMarker.Readable(clip?.marker, sensitive = clip?.sensitive == true, age = clip?.let { age })
        }

        override fun clear() {
            clears++
            clip = null
        }

        /** A clear without a read, which Android allows without focus. */
        var unseenClears = 0

        override fun clearUnseen() {
            unseenClears++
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

    /** `PowerManager.isInteractive`: false once the screen went off. */
    private var screenOn = true
    private lateinit var clock: DeviceClock

    private fun TestScope.clipboard(): SensitiveClipboard {
        clock = DeviceClock(testScheduler)
        return SensitiveClipboard(port, backgroundScope, clock, interactive = { screenOn }, newMarker = { "marker-${++markers}" })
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

    /**
     * A refused copy says so and changes nothing: the earlier sensitive copy is still on the clipboard, so it is still
     * held, and still cleared when its own 60 seconds are up. Planted: the refused copy forgets the earlier one.
     */
    @Test
    fun aRefusedCopyLeavesTheEarlierOneAndItsClear() = runTest {
        val clipboard = clipboard()
        assertTrue(clipboard.copy("FAKE-test-earlier", sensitive = true))
        elapse(30.seconds)
        port.refuses = true
        assertFalse(clipboard.copy("FAKE-test-refused", sensitive = true))
        assertFalse(clipboard.copy("FAKE-test-refused", sensitive = false))
        assertEquals("FAKE-test-earlier", port.clip?.text)
        assertTrue(clipboard.sensitiveCopyHeld!!.value)
        elapse(30.seconds)
        assertNull(port.clip, "the earlier copy goes when its own time is up")
        assertFalse(clipboard.sensitiveCopyHeld!!.value)
    }

    /**
     * Review of 0.5.1 (B1p), L2: the earlier copy is still known to be the app's after a refused one, so the screen going
     * off still clears it, without the read Android refuses then. Planted: `knownOurs = false` on a refusal.
     */
    @Test
    fun aRefusedCopyLeavesTheEarlierOneKnownSoTheScreenGoingOffClearsIt() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        assertTrue(clipboard.copy("FAKE-test-earlier", sensitive = true))
        port.refuses = true
        assertFalse(clipboard.copy("FAKE-test-refused", sensitive = true))

        screenOn = false
        port.readable = false
        clipboard.onScreenOff()
        assertNull(port.clip, "cleared as the screen went off")
        assertEquals(1, port.unseenClears)
    }

    /**
     * The same review: a refused copy replaced nothing, so a sensitive clip of an ended process is still looked for at the
     * next focus. Planted: `orphanChecked = true` before the refused put.
     */
    @Test
    fun aRefusedCopyStillLetsTheNextFocusAdoptAClipOfAnEndedProcess() = runTest {
        port.clip = FakeClipboard.Clip("FAKE-test-orphan", sensitive = true, marker = "old-process")
        port.age = 90.seconds
        port.refuses = true
        val clipboard = clipboard()
        assertFalse(clipboard.copy("FAKE-test-refused", sensitive = true))
        assertEquals("FAKE-test-orphan", port.clip?.text)

        clipboard.onReadable()
        assertNull(port.clip, "the clip of the ended process is past its 60 seconds")
    }

    /** Nothing was copied, so nothing is held and no timer runs. */
    @Test
    fun aRefusedCopyIsNotHeld() = runTest {
        val clipboard = clipboard()
        port.refuses = true
        assertFalse(clipboard.copy("FAKE-test-refused", sensitive = true))
        assertFalse(clipboard.sensitiveCopyHeld!!.value)
        elapse(60.seconds)
        assertEquals(0, port.clears)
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

    /**
     * pock8s's third device walk, S9, which poctos shares by the same lock and clipboard: a sensitive copy, another app
     * for more than 60 seconds, back. Android froze the app, its timer and its lock read nothing, and on the return the
     * unlock prompt took the focus before the activity's focus callback ran: the gain and the loss reached the main thread
     * together, as one loss, and no read happened. Here the read at the focus is refused (the focus already moved on); the
     * prompt's close tries again and clears.
     */
    private fun TestScope.copiedThenAwayPastTheMark(): SensitiveClipboard {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        clipboard.onFocusLost()
        clipboard.onBackground()
        port.readable = false
        elapse(60.seconds)
        clipboard.onLock()
        clock.frozen = 33.seconds
        assertEquals("FAKE-test-value", port.clip?.text, "refused at the mark and at the lock, in the background")
        return clipboard
    }

    @Test
    fun aFocusWhoseReadIsRefusedLeavesTheClearToThePromptsClose() = runTest {
        val clipboard = copiedThenAwayPastTheMark()
        clipboard.onReadable()
        clipboard.onFocusLost()
        assertEquals("FAKE-test-value", port.clip?.text, "the prompt had the focus before the read")

        port.readable = true
        clipboard.retryDueClear()
        assertNull(port.clip, "cleared when the prompt closed with poctos in front")
        assertEquals(1, port.clears)
        assertEquals(0, port.unseenClears)
    }

    /** Home out of the prompt: the close cannot read either; the clear stays due for the next focus, never blind. */
    @Test
    fun aPromptLeftWithHomeKeepsTheClearDueAndNeverClearsUnseen() = runTest {
        val clipboard = copiedThenAwayPastTheMark()
        clipboard.onFocusLost()
        clipboard.retryDueClear()
        clipboard.onBackground()
        screenOn = false
        clipboard.onScreenOff()
        clipboard.onLock()
        assertEquals("FAKE-test-value", port.clip?.text, "no read, so no clear: it may be another app's copy by now")
        assertEquals(0, port.unseenClears)

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip, "cleared at the next focus")
    }

    @Test
    fun aRetryLeavesWhatAnotherAppCopiedSince() = runTest {
        val clipboard = copiedThenAwayPastTheMark()
        port.copiedElsewhere("shopping list")
        port.readable = true
        clipboard.retryDueClear()
        clipboard.onReadable()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.clears)
    }

    /** The mark passed while frozen, and no timer or lock said so yet: the prompt's close compares the time itself. */
    @Test
    fun aRetryAfterTheMarkPassedWhileFrozenClears() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        clock.frozen = 61.seconds
        clipboard.retryDueClear()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    @Test
    fun aRetryClearsNothingBeforeTheTimeIsUpOrAfterTheClear() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        elapse(30.seconds)
        clipboard.retryDueClear()
        assertEquals("FAKE-test-value", port.clip?.text, "not before the mark")
        elapse(30.seconds)
        assertNull(port.clip)
        clipboard.retryDueClear()
        assertEquals(1, port.clears)
    }

    /**
     * pock8s's S9, the same in poctos: "Copied…" stayed on screen after the lock had cleared the clipboard. The log follows
     * [SensitiveClipboard.sensitiveCopyHeld]: true from a sensitive copy until it is cleared, replaced or the app locks.
     */
    @Test
    fun aSensitiveCopyIsHeldUntilItIsClearedReplacedOrTheAppLocks() = runTest {
        val clipboard = clipboard()
        val held = clipboard.sensitiveCopyHeld!!
        assertFalse(held.value)
        clipboard.copy("FAKE-test-value", sensitive = true)
        assertTrue(held.value)
        clipboard.onBackground()
        assertTrue(held.value, "away, the copy waits on the clipboard")
        elapse(60.seconds)
        assertFalse(held.value, "cleared after 60 seconds")

        clipboard.copy("FAKE-test-value", sensitive = true)
        clipboard.copy("web-7d4b9", sensitive = false)
        assertFalse(held.value, "replaced by a plain copy")

        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onLock()
        assertEquals("FAKE-test-value", port.clip?.text, "the clear waits for the focus")
        assertFalse(held.value, "but the lock ends what the notice said")

        port.readable = true
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.copiedElsewhere("shopping list")
        assertFalse(held.value, "another app's copy replaced it")

        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clock.frozen = 70.seconds
        port.readable = true
        clipboard.retryDueClear()
        assertFalse(held.value, "cleared when the prompt closed")
    }

    /** A copy a new process adopts from an ended one was never this process's notice: nothing is said to be held. */
    @Test
    fun anAdoptedOrphanIsNotHeld() = runTest {
        port.put("FAKE-test-value", sensitive = true, marker = "ended-process")
        port.age = 10.seconds
        val clipboard = clipboard()
        clipboard.onReadable()
        assertFalse(clipboard.sensitiveCopyHeld!!.value)
        elapse(50.seconds)
        assertNull(port.clip, "still cleared when its time is up")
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

    /** The screen goes off while the app is in front. Android refuses the read once the keyguard has the focus. */
    private fun screenOff() {
        screenOn = false
        port.readable = false
    }

    /**
     * Second device walk, S1: copy, power key. The app's window had focus until the device stopped being interactive,
     * so the clip is still the app's: it is cleared at that focus loss without a read, not left until the next focus.
     */
    @Test
    fun theScreenGoingOffWhileTheAppIsInFrontClearsWithoutARead() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onFocusLost()
        assertNull(port.clip)
        assertEquals(1, port.unseenClears)
        clipboard.onScreenOff()
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals(1, port.unseenClears, "once")
        assertEquals(0, port.clears)
    }

    /** The broadcast or the lock may come before the focus callback: they clear without a read the same way. */
    @Test
    fun theScreenOffBroadcastAndTheLockClearWithoutAReadWhileTheAppHadFocus() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onScreenOff()
        assertNull(port.clip, "at the broadcast")

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onLock()
        assertNull(port.clip, "at the lock")
        assertEquals(2, port.unseenClears)
        assertEquals(0, port.clears)
    }

    /** poctos was in the background when the screen went off: nothing is known, so the clear waits for the next focus. */
    @Test
    fun theScreenGoingOffWhileTheAppIsInTheBackgroundLeavesTheClipUntilTheNextFocus() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onFocusLost()
        screenOff()
        clipboard.onScreenOff()
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals("FAKE-test-value", port.clip?.text)
        assertEquals(0, port.unseenClears)

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    /**
     * Split screen: the app beside poctos may copy only with the focus, and poctos hears of every change while it holds
     * it. So the screen going off with poctos focused clears without a read; with the app beside focused, it waits.
     */
    @Test
    fun inSplitScreenOnlyTheFocusDecides() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onFocusLost()
        screenOff()
        clipboard.onScreenOff()
        assertEquals("FAKE-test-value", port.clip?.text, "the app beside had the focus")

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onFocusLost()
        assertNull(port.clip, "poctos had the focus")
        assertEquals(1, port.unseenClears)
    }

    /** What another app copied while poctos was in the background stays when the screen goes off, and at the next focus. */
    @Test
    fun anotherAppsClipIsLeftAloneWhenTheScreenGoesOffWhileTheAppIsInTheBackground() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onFocusLost()
        port.copiedElsewhere("shopping list")
        screenOff()
        clipboard.onScreenOff()
        clipboard.onLock()
        elapse(60.seconds)
        screenOn = true
        port.readable = true
        clipboard.onReadable()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.unseenClears)
        assertEquals(0, port.clears)
    }

    /** A change by another app seen while poctos has the focus ends its claim: the screen going off clears nothing. */
    @Test
    fun anotherAppsCopySeenWithFocusIsNeverClearedUnseen() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.copiedElsewhere("shopping list")
        screenOff()
        clipboard.onFocusLost()
        clipboard.onLock()
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.unseenClears)
    }

    /** A screen-off held while the app was frozen arrives with the screen on again: it clears nothing, a new copy stays. */
    @Test
    fun aHeldScreenOffThatArrivesWithTheScreenOnClearsNothing() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        clipboard.onScreenOff()
        assertEquals("FAKE-test-value", port.clip?.text)
        assertEquals(0, port.unseenClears + port.clears)
    }

    /**
     * pock8s's review: the lock or the timer runs while the screen is still on and before the focus callback, as when
     * the system's prompt or another window took the focus a moment ago. The clip may not be the app's any more: no
     * clear without a read; the clear is due and runs at the next focus.
     */
    @Test
    fun aLockOrTheTimeUpWithTheScreenOnBeforeTheFocusCallbackNeverClearsUnseen() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals("FAKE-test-value", port.clip?.text)
        assertEquals(0, port.unseenClears)

        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        assertEquals(1, port.clears)
        assertEquals(0, port.unseenClears)
    }

    /** A copy made while the app's window had no focus (before the first focus) is not known to be the app's. */
    @Test
    fun aCopyMadeWithoutFocusIsNotKnownToBeTheAppsAndIsNeverClearedUnseen() = runTest {
        val clipboard = clipboard()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onScreenOff()
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals("FAKE-test-value", port.clip?.text)
        assertEquals(0, port.unseenClears)

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        assertNull(port.clip)
        assertEquals(1, port.clears)
    }

    /**
     * The notification shade or a system dialog took the focus with the screen on and gave it back: the read at that
     * focus sees the app's marker, so the clip is known to be the app's again and the screen going off clears it.
     */
    @Test
    fun theFocusBackAfterAMenuOrTheShadeKnowsTheClipAgain() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onFocusLost()
        port.readable = true
        clipboard.onReadable()
        assertEquals("FAKE-test-value", port.clip?.text)

        screenOff()
        clipboard.onFocusLost()
        assertNull(port.clip)
        assertEquals(1, port.unseenClears)
    }

    /**
     * pock8s's review: the focus loss never came (the window went away, the main thread was busy), only the stop.
     * Another app's copy after that, which the app is not told of, stays when the screen goes off.
     */
    @Test
    fun theBackgroundEndsTheClaimWhenTheFocusLossNeverCame() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        port.readable = false
        clipboard.onBackground()
        port.copiedElsewhere("shopping list")
        screenOff()
        clipboard.onScreenOff()
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals("shopping list", port.clip?.text)
        assertEquals(0, port.unseenClears)
        assertEquals(0, port.clears)
    }

    /** The other order: the screen goes off with the app in front, it clears, and the stop that follows changes nothing. */
    @Test
    fun theStopAfterTheScreenWentOffComesAfterTheClear() = runTest {
        val clipboard = clipboard()
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onScreenOff()
        assertNull(port.clip, "at the broadcast, before the stop")
        clipboard.onBackground()

        screenOn = true
        port.readable = true
        clipboard.onReadable()
        clipboard.copy("FAKE-test-value", sensitive = true)
        screenOff()
        clipboard.onFocusLost()
        assertNull(port.clip, "at the focus loss, before the stop")
        clipboard.onBackground()
        clipboard.onLock()
        elapse(60.seconds)
        assertEquals(2, port.unseenClears)
        assertEquals(0, port.clears)
    }
}
