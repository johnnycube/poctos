package io.github.johnnycube.poctos.app.clipboard

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.MainActivity
import io.github.johnnycube.poctos.app.PoctosApplication
import io.github.johnnycube.poctos.app.lock.LockState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * pock8s's device walk S1, which poctos shares by the same code: a Secret's value copied, the app in the background over
 * the 60-second mark, and back: the value was still on the clipboard 102 seconds after the copy and after a lock and an
 * unlock. A clear that waits must run when the activity's window gets focus, first, locked or not; a composition saw the
 * focus too late or not at all.
 *
 * Robolectric runs the app's timer whenever its clock moves, so the timer cannot be held back here as Android's freezer
 * holds it; `SensitiveClipboardTest` proves the clear at focus once the time ran out without the timer. This test proves
 * the wiring with the other clear only focus starts: a sensitive clip of an ended process, whose time ran out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class ClipboardFocusWiringTest {
    init {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val graph get() = (compose.activity.application as PoctosApplication).graph
    private val system get() = compose.activity.getSystemService(ClipboardManager::class.java)

    private fun text(): CharSequence? = system.primaryClip?.getItemAt(0)?.text

    @Test
    fun theWindowsFocusClearsAClipWhoseTimeRanOutWhileTheAppIsLocked() {
        assertIs<LockState.Locked>(graph.appLock.state.value)
        // Copied by a process that ended before its timer ran.
        val ended = CoroutineScope(Job().apply { cancel() })
        SensitiveClipboard(AndroidClipboardPort(compose.activity.application), ended).copy("FAKE-test-value", sensitive = true)
        ShadowSystemClock.advanceBy(102.seconds.toJavaDuration())
        assertEquals("FAKE-test-value", text())

        compose.activity.onWindowFocusChanged(true)

        assertFalse(system.hasPrimaryClip() && text() == "FAKE-test-value", "cleared at the focus")
    }

    @Test
    fun aFocusLeavesAnotherAppsClip() {
        system.setPrimaryClip(ClipData.newPlainText("notes", "shopping list"))
        ShadowSystemClock.advanceBy(102.seconds.toJavaDuration())
        compose.activity.onWindowFocusChanged(true)
        assertEquals("shopping list", text())
    }
}
