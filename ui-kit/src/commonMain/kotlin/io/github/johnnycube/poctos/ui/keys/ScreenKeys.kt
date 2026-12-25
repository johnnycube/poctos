package io.github.johnnycube.poctos.ui.keys

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * Which of the [AppKey]s work now, and what they do: a screen offers its keys while it is composed ([offersKeys]), an
 * `Overlay` takes them away while it is open, and [KeyHost] hands the key events here. [available] is what works at
 * this moment, and Android's overview shows exactly that. While the app is locked no screen is composed, so nothing is
 * offered.
 *
 * Keys arrive only after the control with the focus refused them, so a character typed into a text field is the
 * field's. A key acts once however long it is held.
 *
 * [unlocked] is asked for every key and for the overview, live: the lock takes effect at once, but the screens it
 * covers are gone only with the next frame, and a key between the two must do nothing. [canceled] is the platform's word
 * that a key let go was taken away instead, as Android says when the window lost the focus under a held key.
 */
@Stable
class ScreenKeys(
    private val unlocked: () -> Boolean = { true },
    private val canceled: (KeyEvent) -> Boolean = { false },
    /** Where the focus goes when the screens change; the app's root passes one that outlives them. */
    val memory: FocusMemory = FocusMemory(),
) {
    internal class Offer(val rank: Int) {
        /** State, for [available]; the actions are not, as they are only called. */
        var keys by mutableStateOf<Set<AppKey>>(emptySet())
        var actions: Map<AppKey, () -> Unit> = emptyMap()
        var focused by mutableStateOf(false)
    }

    /**
     * [oldKeys]: held since before it opened, and not its own until they were let go. [pane]: the rank of the pane it stands
     * in, null for one over the whole window.
     */
    internal class OpenOverlay(
        val oldKeys: MutableSet<Key>,
        var close: () -> Unit,
        val pane: Int? = null,
        val takeFocus: () -> Unit = {},
    )

    internal val offers = mutableStateListOf<Offer>()
    internal val overlays = mutableStateListOf<OpenOverlay>()

    /** Whether something inside the [KeyHost] has the keyboard focus. */
    internal var hasFocus by mutableStateOf(false)

    /** A control has the focus, not only the quiet start of a pane. */
    internal val holdsFocus: Boolean get() = hasFocus && panes.none { it.start.active } && !start.active

    internal val panes = mutableListOf<Pane>()
    internal val start = QuietFocus()

    private val held = mutableSetOf<Key>()

    /** The held keys that already did what they do: their repeats are nobody's, also after the focus moved. */
    private val acted = mutableSetOf<Key>()
    private var repeated = false

    /** A sheet or a question is open: it is answered or closed first, so no key but Esc does anything. */
    val covered: Boolean get() = overlays.isNotEmpty()

    /**
     * Whether a sheet or a question is open, but none inside the pane [rank]; null for what is in no pane, as the dock. A
     * sheet covers its own pane, and a screen reader could still walk out of it into what stands beside or below.
     */
    fun coversPane(rank: Int?): Boolean = covered && (rank == null || overlays.none { it.pane == rank })

    /** The keys that do something now, in the order of the list. */
    val available: List<AppKey>
        get() = when {
            !unlocked() -> emptyList()
            covered -> listOf(AppKey.BACK)
            else -> AppKey.entries.filter { offerOf(it) != null }
        }

    /** Closes the topmost sheet or question, as its own close button does. */
    fun closeOverlay() {
        if (unlocked()) overlays.lastOrNull()?.close?.invoke()
    }

    /** With two panes the one that has the focus answers, else the one opened last. */
    private fun offerOf(key: AppKey): Offer? {
        val able = offers.filter { key in it.keys }
        val focused = able.filter { it.focused }.maxByOrNull { it.rank }
        // The arrow keys are the list's only while the focus is in it.
        return if (key == AppKey.PREVIOUS_MACHINE || key == AppKey.NEXT_MACHINE) focused else focused ?: able.maxByOrNull { it.rank }
    }

    /**
     * Sees every key first, to know which are held. It takes only the repeats of a key that already acted: `/` moves the
     * focus into the filter, and held a moment longer it would type there.
     */
    internal fun watch(event: KeyEvent): Boolean {
        when (event.type) {
            KeyEventType.KeyDown -> {
                repeated = !held.add(event.key)
                // After a click the sheet has no focus yet. With the first key it starts there, or Tab would move what
                // is behind the sheet and the ring would not be seen.
                overlays.lastOrNull()?.takeFocus?.invoke()
                return repeated && event.key in acted
            }
            KeyEventType.KeyUp -> letGo(event.key)
        }
        return false
    }

    /**
     * The same before a keyboard app sees the key, which it does as soon as a field has the focus: `/` gives it to the
     * filter, and the app would type the repeats of the press there. It may keep the release too, so that counts here.
     */
    internal fun watchBeforeKeyboardApp(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyUp) letGo(event.key)
        return event.type == KeyEventType.KeyDown && event.key in acted
    }

    private fun letGo(key: Key) {
        held -= key
        acted -= key
    }

    /** A release that is none: the platform took the press away. */
    internal fun takenAway(event: KeyEvent): Boolean = event.type == KeyEventType.KeyUp && canceled(event)

    /** The window lost the focus: whatever is let go now is let go elsewhere, and the next press is a new one. */
    internal fun forgetHeld() {
        held.clear()
        acted.clear()
        overlays.forEach { it.oldKeys.clear() }
    }

    /** The keys held at this moment, for an overlay that opens under them. */
    internal fun heldNow(): Set<Key> = held.toSet()

    /** True when the key was one of the app's, done or not; a list moves its own focus, so its arrows stay with it. */
    internal fun onKey(event: KeyEvent): Boolean {
        val key = AppKey.of(event) ?: return false
        // Taken, not passed on: Android would make a Back of an Esc that nobody took.
        if (!unlocked()) return true
        if (key == AppKey.BACK) {
            // Esc acts when it is let go and is always taken, or Android would turn it into a Back of its own.
            if (event.type == KeyEventType.KeyUp && !canceled(event)) if (covered) closeOverlay() else run(key)
            return true
        }
        if (covered || event.type != KeyEventType.KeyDown || offerOf(key)?.actions?.get(key) == null) return false
        if (!repeated) {
            acted += event.key
            run(key)
        }
        return true
    }

    private fun run(key: AppKey) {
        offerOf(key)?.actions?.get(key)?.invoke()
    }
}

/** The keys of the app around; null in a preview or a test of one component, where no key is offered. */
val LocalScreenKeys = staticCompositionLocalOf<ScreenKeys?> { null }

/** Which pane a screen stands in: the one opened later has the higher rank. Null outside the panes. */
internal val LocalPaneRank = staticCompositionLocalOf<Int?> { null }

/** Out of a screen reader's reach while [outOfReach], drawn as ever. After a test tag, which it then leaves. */
fun Modifier.silentWhile(outOfReach: Boolean): Modifier = if (outOfReach) clearAndSetSemantics {} else this

/** The shell's own keys stand behind those of every screen. */
const val SHELL_RANK: Int = -1

/**
 * Offers [actions] while this is composed, on the root of a screen. An empty action says that the key is answered
 * further in, as a list's arrow keys are: it is listed and left to the list.
 */
@Composable
fun Modifier.offersKeys(actions: Map<AppKey, (() -> Unit)?>, rank: Int = LocalPaneRank.current ?: 0): Modifier {
    val keys = LocalScreenKeys.current ?: return this
    val offer = remember(keys, rank) { ScreenKeys.Offer(rank) }
    SideEffect {
        offer.keys = actions.keys.toSet()
        offer.actions = actions.mapNotNull { (key, action) -> action?.let { key to it } }.toMap()
    }
    DisposableEffect(keys, offer) {
        keys.offers += offer
        onDispose { keys.offers -= offer }
    }
    return onFocusChanged { offer.focused = it.hasFocus }
}
