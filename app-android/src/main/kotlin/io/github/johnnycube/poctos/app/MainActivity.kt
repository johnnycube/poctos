package io.github.johnnycube.poctos.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import io.github.johnnycube.poctos.R
import io.github.johnnycube.poctos.app.lock.LockState

/**
 * The single activity. A `FragmentActivity` because BiometricPrompt hosts its UI in fragments. Everything it shows sits
 * behind the lock gate of [PoctosApp]: the first frame of every process is the lock screen.
 */
class MainActivity : FragmentActivity() {
    private val shortcuts = ShortcutOverview()
    private val presses = OwnPresses()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge to edge: the dock and the rail pad themselves for the system bars.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // FLAG_SECURE and overlay hiding come from SecureWindowPolicy, registered in PoctosApplication.
        val graph = (application as PoctosApplication).graph
        // Before the activity starts: result launchers must be registered on every creation, rotation included.
        graph.talosconfigSources.attach(this)
        graph.localNetworkAccess.attach(this)
        setContent { PoctosApp(graph, shortcuts) }
    }

    /**
     * Before everything in the window that takes a key: a key held since another window, as the system's prompt, does
     * nothing. Lint takes the `super` for a call of androidx's own, which only restricts its override of Android's method.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = !presses.owns(event) || super.dispatchKeyEvent(event)

    /** Android asks when the user opens its overview of the shortcuts (Meta and `/`). A locked app has none. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val lock = (application as PoctosApplication).graph.appLock
        if (lock.state.value is LockState.Unlocked) shortcuts.group(getString(R.string.app_name))?.let(data::add)
    }

    /**
     * The window has focus: only now does Android let the app read the clipboard and see whether a sensitive copy is still
     * its own, so a clear that had to wait (its 60 seconds ran out or the app locked while another window had focus, or
     * while Android froze the app in the background) runs here, first, locked or not. Not `onResume` or `onStart`: the
     * app may be resumed behind the system's prompt or another window that holds the focus. The lock screen asks for its
     * prompt only after this ran (`LockGate`): Android delivers a gain of the focus quickly followed by its loss as the
     * loss alone, so a prompt asked for at the resume could take the focus before this read (pock8s's third device walk,
     * S9). The prompt's close tries a due clear again (`SensitiveClipboard.retryDueClear`).
     *
     * A focus lost goes to the clipboard too: with the screen going off, it is the last moment the app knows its copy is
     * still on the clipboard, and the copy goes now (`SensitiveClipboard.onFocusLost`). The callback arrives at once:
     * the app is in front, so Android does not freeze it.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        val clipboard = (application as PoctosApplication).graph.sensitiveClipboard
        if (hasFocus) clipboard.onReadable() else clipboard.onFocusLost()
        presses.onWindowFocusChanged(hasFocus)
        super.onWindowFocusChanged(hasFocus)
    }
}
