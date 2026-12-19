package io.github.johnnycube.poctos.app.platform

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import io.github.johnnycube.poctos.ui.keys.FocusMemory
import io.github.johnnycube.poctos.ui.keys.LocalScreenReader

/**
 * Leaves a screen reader where it is when something scrolls. In keyboard mode, which a typed PIN is enough for, Compose
 * reports after every scroll that the screen reader went to the control that has the keyboard's focus, so that its frame
 * follows that control. The reader is seldom there: the system then takes its focus away from where it is, and TalkBack
 * starts the screen again, in a followed log at every line. For the whole process, before the first composition.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun leaveScreenReaderInPlace() {
    AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled = false
}

/**
 * Tells [content] whether a screen reader that moves by touch is on (TalkBack), and [memory] which control it is on. A
 * screen reader gives a control its own focus, not the keyboard's, and Compose offers no way to see it: the events the
 * app itself sends to the service are read on their way out, and of the control only its test tag, which is its resource
 * id. Nothing is kept of what is read.
 */
@Composable
fun ProvideScreenReader(memory: FocusMemory, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var on by remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        on = manager.isTouchExplorationEnabled
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    val compose = LocalView.current
    DisposableEffect(compose, memory, on) {
        // The parent of the view Compose draws into: every event of the app's controls passes it.
        val parent = compose.parent as? ViewGroup
        if (on) {
            parent?.accessibilityDelegate = ReaderFocus(compose, memory)
            memory.bringReader = { tag -> bringReaderToFocus(compose, tag) }
            memory.readerIsThere = { readerIsOnFocus(compose) }
        }
        // Without asking [on], which is false already when this runs because the screen reader went.
        onDispose {
            parent?.accessibilityDelegate = null
            memory.bringReader = { false }
            memory.readerIsThere = { false }
        }
    }
    CompositionLocalProvider(LocalScreenReader provides on, content = content)
}

/**
 * Gives the control that has the focus the screen reader's own too, as a screen reader does itself. No event of a focus is
 * sent for a control that has it already.
 */
private fun bringReaderToFocus(compose: View, tag: String?): Boolean {
    val focused = focusedNode(compose) ?: return false
    if (tag != null && focused.config.getOrNull(SemanticsProperties.TestTag) == tag) return false
    // After the event that tells where it is now, which the system still has to take up.
    return compose.post {
        compose.accessibilityNodeProvider?.performAction(focused.id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }
}

private fun readerIsOnFocus(compose: View): Boolean =
    focusedNode(compose)?.let { compose.accessibilityNodeProvider?.createAccessibilityNodeInfo(it.id)?.isAccessibilityFocused } == true

private fun focusedNode(compose: View): SemanticsNode? =
    (compose as? RootForTest)?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = false).orEmpty()
        .lastOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }

private class ReaderFocus(private val compose: View, private val memory: FocusMemory) : View.AccessibilityDelegate() {
    override fun onRequestSendAccessibilityEvent(host: ViewGroup, child: View, event: AccessibilityEvent): Boolean {
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> {
                val node = compose.accessibilityNodeProvider?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                memory.readerAt(node?.viewIdResourceName)
            }
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED -> memory.readerLeft()
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> memory.readerTouches()
        }
        return super.onRequestSendAccessibilityEvent(host, child, event)
    }
}
