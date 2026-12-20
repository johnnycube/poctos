package io.github.johnnycube.poctos.ui.keys

import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * Where the focus belongs, for a keyboard and a screen reader alike (spec, "Keys and pointer"). One rule:
 *
 * - a screen that opens gets the focus on its title ([screenTitle]), so the next step goes into it;
 * - Back returns it to the row that screen was left by ([rememberLeaving]);
 * - a rotation, another layout or a lock in between keeps it on the control it was on ([focusPlace]).
 *
 * A place is known by a key, as a rule its test tag, so the same control is found again in another layout: Home in the
 * dock and in the rail, a machine as a row and in the table. The keys and the routes are all that is saved, and they
 * name what the saved stack names already, ids and hostnames; never a text from a screen. The memory belongs above the app
 * lock, whose own screen has no places.
 *
 * Who only touches the screen sees no focus move: without a keyboard or a screen reader nothing is asked for, except for
 * a text field that was being typed into.
 */
@Stable
class FocusMemory private constructor(
    /** The screen on top when the focus was last settled. */
    private var top: String?,
    /** The place that has the focus, or had it last. */
    private var at: String?,
    left: Map<String, String>,
    typing: Boolean,
    /** From saved state, for a window that is new, as after a turn. */
    restored: Boolean,
) {
    constructor() : this(null, null, emptyMap(), typing = false, restored = false)

    /** The row each open screen was left by. */
    private val left = left.toMutableMap()

    /** The on-screen keyboard is open: the field with the focus is being typed into. */
    internal var typing = typing
        private set

    /** A turned device or an unlock starts without the keyboard, which comes back with the focus of the field. */
    private var keyboardDue = typing

    /** Another one in tests. */
    internal var clock: TimeSource = TimeSource.Monotonic

    /** When the on-screen keyboard closed last. */
    private var closed: TimeMark? = null

    /** Typing until the window went: a turn closes the keyboard first, and takes the window half a second later. */
    private val typedAsItWent: Boolean get() = typing || closed?.let { it.elapsedNow() < WENT_TOGETHER } == true

    internal fun keyboard(open: Boolean) {
        if (!open && (keyboardDue || comingBack)) return
        keyboardDue = false
        if (typing && !open) closed = clock.markNow()
        typing = open
        if (open) keptClosed = null
    }

    /**
     * Where the focus was when the content went, or the window with it, until [settle] brought it back. A new window in
     * keyboard mode gives the focus to its first control by itself, before anybody can ask, and a turn may make a second
     * new window right after the first.
     */
    private var due: String? = at

    /** From then until [settle] is done nobody chose what has the focus. */
    private var settling = restored

    /**
     * This window follows one in which a field was being typed into, as after a turn, and the keyboard is not back for good
     * ([bringKeyboardBack]). Until then one that closes says nothing about the user.
     */
    private var comingBack = restored && typing

    /** When the keyboard opened first in this window. */
    private var cameBack: TimeMark? = null

    /** The text field that got the focus last. */
    private var field: FocusPlace? = null

    /**
     * In a window that follows one in which a field was typed into, from when it has the focus: asks for the on-screen keyboard
     * again until it is [open] for good. Android starts the keyboard for the new window before a field takes input. Held sideways
     * the keyboard app then covers the whole screen, and closes itself when the field comes. The app hears of that late, on a busy
     * device seconds after the keyboard counted as open, and it may open and close in between. So one is open for good after
     * [STAYS_OPEN], but not before [CLOSES_ITSELF] went by since the first opening. What closes later was closed by the user.
     */
    internal suspend fun bringKeyboardBack(open: Flow<Boolean>, show: () -> Unit) {
        open.takeWhile { comingBack }.collectLatest { isOpen ->
            if (isOpen) {
                val first = cameBack ?: clock.markNow().also { cameBack = it }
                delay(maxOf(STAYS_OPEN, CLOSES_ITSELF - first.elapsedNow()))
            } else {
                repeat(KEYBOARD_ASKS) {
                    // It may be on its way, for the field or since the last asking.
                    delay(KEYBOARD_OPENS)
                    if (field?.focus?.active == true) show()
                }
            }
            comingBack = false
            keyboard(isOpen)
        }
    }

    /** The window's content goes, as at a lock, and its keyboard with it: what was typed into then counts. */
    internal fun windowGoes() {
        typing = typedAsItWent
        keyboardDue = typing
        settling = true
        due = due ?: at
    }

    private val places = mutableListOf<FocusPlace>()
    private val titles = mutableListOf<ScreenTitle>()
    private val lists = mutableListOf<ListOfPlaces>()

    /** [screen] is left by the control [key]: Back returns to it. For a row [rememberLeaving], for the chrome this. */
    fun leavingBy(screen: String?, key: String) {
        if (screen != null) left[screen] = key
        at = key
    }

    /** The next visit of [screen] starts at its title: it is asked for by name, not by going back to it. */
    fun startsAnew(screen: String) {
        left -= screen
    }

    /** The place the screen reader is on now, null while it is on a text or on a control that is no place. Composables read it. */
    internal var readerOn: String? by mutableStateOf(null)
        private set

    /**
     * Brings the screen reader, which is on the control with this test tag, to the one that has the focus; false if it is
     * there. Set by the platform while a screen reader is on.
     */
    var bringReader: (String?) -> Boolean = { false }

    /**
     * A window that is new, or was behind the prompt of the lock, got its focus back, and the screen reader has not shown yet
     * where it is in it. It looks at no focus until the window stands still, which takes it a second or more, and then
     * begins at the first text.
     */
    private var readerToCome: TimeMark? = null

    /** Whether the screen reader is on the control that has the focus. Set by the platform while a screen reader is on. */
    var readerIsThere: () -> Boolean = { false }

    /** What has the focus now is new: a screen reader may have chosen the first text by itself before it hears of it. */
    internal suspend fun readerComes() {
        readerToCome = clock.markNow()
        notIfThere()
    }

    /** Where the screen reader is already no event will come, and the next one is the user's own step. */
    private suspend fun notIfThere() {
        if (readerToCome == null) return
        // The platform sees the new focus a frame later.
        repeat(2) { withFrameNanos {} }
        if (readerIsThere()) readerToCome = null
    }

    /** A finger explores the screen: it says itself where the screen reader goes. */
    fun readerTouches() {
        readerToCome = null
    }

    /** The test tag of what the screen reader is on, a place or not. */
    internal var readerTag: String? = null
        private set

    /** The screen reader let go of what it was on, and is on nothing here until it comes to something. */
    fun readerLeft() {
        readerTag = null
    }

    /**
     * The screen reader is on the control [tag]. On a text or a control that is no place, the last place stays the one to
     * come back to.
     */
    fun readerAt(tag: String?) {
        val comes = readerToCome?.let { it.elapsedNow() < READER_CAME } == true
        readerToCome = null
        if (comes && bringReader(tag)) return
        readerTag = tag
        val place = places.lastOrNull { it.tag == tag }
        readerOn = place?.key
        if (place == null) return
        at = place.key
        place.onReader()
    }

    internal fun focusedAt(place: FocusPlace) {
        at = place.key
        if (place.field) field = place
        // By its own choice the user opens the keyboard; by ours, or the new window's, it stays as it was.
        val chosenByUs = place === given || settling
        given = null
        keptClosed = place.takeIf { it.field && !typing && chosenByUs }
    }

    /** As [focusedAt] for a field in a sheet, which is no place the screens come back to: only the keyboard is of interest. */
    internal fun focusedInSheet(place: FocusPlace) {
        field = place
        val chosenByUs = place === given || settling
        given = null
        keptClosed = place.takeIf { !typing && chosenByUs }
    }

    internal fun add(place: FocusPlace) = places.add(place)

    internal fun remove(place: FocusPlace) = places.remove(place)

    internal fun add(title: ScreenTitle) = titles.add(title)

    internal fun remove(title: ScreenTitle) = titles.remove(title)

    internal fun add(list: ListOfPlaces) = lists.add(list)

    internal fun remove(list: ListOfPlaces) = lists.remove(list)

    /** The control the focus was on, if it is there; null also for a touch, whose focus nobody sees, but for a field. */
    internal fun lastPlace(rule: FocusRule): FocusPlace? =
        place(at)?.takeIf { rule.moves || (it.field && typing) }

    internal fun place(key: String?): FocusPlace? = if (key == null) null else places.lastOrNull { it.key == key && it.takesBack }

    /** A field that has the focus although nobody chose it, and was not being typed into. */
    private var keptClosed: FocusPlace? = null

    /** Who was asked for the focus last; Compose tells of it a little later. */
    private var given: FocusPlace? = null

    /**
     * Gives [place] the focus, and says whether it has it. Compose opens the on-screen keyboard with every focus of a field:
     * it stays closed where nobody was typing ([staysClosed]).
     */
    internal fun give(place: FocusPlace, rule: FocusRule): Boolean {
        given = place.takeIf { !it.focus.active }
        return place.focus.request(rule.inTouch).also { if (!it) given = null }
    }

    /**
     * For a field that begins to take input: at once with the focus, before [focusedAt], and again while a new window settles.
     */
    internal val staysClosed: Boolean
        get() = !typing && (settling || given?.field == true || keptClosed?.focus?.active == true)

    /**
     * Gives the focus to where it belongs now that [screens] are open, the top one last. Nothing at the very first
     * screen of the app, and nothing while [covered]: a sheet has its own focus.
     */
    internal suspend fun settle(screens: List<String>, rule: FocusRule, covered: () -> Boolean) {
        val before = top
        val now = screens.lastOrNull() ?: return
        top = now
        if (before == null) {
            settling = false
            return
        }
        if (before != now) {
            due = null
            at = left.remove(now)
            // A screen that is closed is opened anew the next time.
            left.keys.retainAll(screens.toSet())
            // The keyboard that is still due belonged to the field of the screen that was left.
            if (keyboardDue || comingBack) {
                keyboardDue = false
                comingBack = false
                typing = false
            }
        }
        if (rule.moves || (before == now && typing)) bring(due ?: at, now, rule, covered)
        // Not when this was cancelled: then the window went before.
        due = null
        settling = false
        notIfThere()
    }

    private suspend fun bring(wanted: String?, now: String, rule: FocusRule, covered: () -> Boolean) {
        rule.waitUntilKnown()
        readerToCome = if (rule.reader && settling) clock.markNow() else null
        if (wanted != null && rule.moves && place(wanted) == null && !covered()) lists.toList().forEach { it.scrollTo(wanted) }
        repeat(FRAMES_TO_COMPOSE) {
            if (covered()) return
            if (wanted == null) {
                if (titles.lastOrNull { it.screen == now }?.focus?.request() == true) return
            } else if (place(wanted)?.let { (rule.moves || it.field) && give(it, rule) } == true) {
                return
            }
            withFrameNanos {}
        }
        // The control is not there in this layout, or its list is still asked for.
        if (rule.moves && !covered()) titles.lastOrNull { it.screen == now }?.focus?.request()
    }

    companion object {
        private const val TYPING = "typing"

        internal val Saver = listSaver<FocusMemory, String>(
            save = { memory ->
                listOf(memory.top.orEmpty(), (memory.due ?: memory.at).orEmpty(), if (memory.typedAsItWent) TYPING else "") +
                    memory.left.flatMap { (screen, key) -> listOf(screen, key) }
            },
            restore = { saved ->
                FocusMemory(
                    top = saved[0].ifEmpty { null },
                    at = saved[1].ifEmpty { null },
                    left = saved.drop(3).chunked(2).associate { (screen, key) -> screen to key },
                    typing = saved[2] == TYPING,
                    restored = true,
                )
            },
        )
    }
}

/** One for the app, above everything the lock removes. */
@Composable
fun rememberFocusMemory(): FocusMemory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory() }

/**
 * A screen reader that moves by touch is on (TalkBack). The root of the app provides it; the focus then follows the same
 * rule as a keyboard's, because a screen reader goes where the focus goes.
 */
val LocalScreenReader = staticCompositionLocalOf { false }

/** Whether a focus that moves is seen or heard by anyone: with a keyboard or a screen reader. */
@Stable
internal class FocusRule(private val modes: InputModeManager, val reader: Boolean) {
    val moves: Boolean get() = reader || !inTouch
    val inTouch: Boolean get() = modes.inputMode != InputMode.Keyboard

    /**
     * Android tells a screen reader of a focus only when a control it already knew gets it; it looks for new ones every
     * 100 ms. A keyboard needs no wait.
     */
    suspend fun waitUntilKnown() {
        if (reader) delay(READER_KNOWS)
    }
}

@Composable
internal fun rememberFocusRule(): FocusRule {
    val modes = LocalInputModeManager.current
    val reader = LocalScreenReader.current
    return remember(modes, reader) { FocusRule(modes, reader) }
}

/** See [PlacesInList]. */
internal class ListOfPlaces(private val state: LazyListState) {
    var indexOf: (String) -> Int? = { null }

    /** To the middle, where no header that stays at the top covers it. */
    suspend fun scrollTo(key: String) {
        val index = indexOf(key) ?: return
        state.scrollToItem(index, -state.layoutInfo.viewportSize.height / 2)
    }
}

/**
 * Of a list that draws only what is in sight: [indexOf] is the item of it with the place of that key ([focusPlace]), null
 * for a place elsewhere. Turned sideways a list may begin above the row that had the focus, which is then scrolled to: a row
 * that is not drawn takes no focus.
 */
@Composable
fun PlacesInList(state: LazyListState, indexOf: (String) -> Int?) {
    val memory = LocalScreenKeys.current?.memory ?: return
    val list = remember(state) { ListOfPlaces(state) }
    list.indexOf = indexOf
    DisposableEffect(memory, list) {
        memory.add(list)
        onDispose { memory.remove(list) }
    }
}

internal class FocusPlace(val tag: String, val key: String, val field: Boolean, val takesBack: Boolean) {
    var onReader: () -> Unit = {}
    val focus = AskedFocus()
}

internal class ScreenTitle(val screen: String?) {
    val focus = AskedFocus(only = true)
}

/** The screen a pane shows, as [KeyPane] names it. */
internal val LocalPaneScreen = staticCompositionLocalOf<String?> { null }

/**
 * A control the focus can be brought back to ([FocusMemory]), and its test tag, under which it is remembered. In front of
 * the control's own focus target. [key] where the tag holds a name that is saved nowhere else, as a cluster's. [field]: a
 * text field, which keeps the focus also for who only touches the screen, while it is being typed into. [onReader]: a
 * screen reader came to it, which gives it no focus of its own.
 * [takesBack] false: it is never given the focus, another control with the same [key] gets it instead, as for a button that
 * begins a write.
 */
@Composable
fun Modifier.focusPlace(
    tag: String,
    key: String = tag,
    field: Boolean = false,
    takesBack: Boolean = true,
    onReader: () -> Unit = {},
): Modifier {
    val memory = LocalScreenKeys.current?.memory ?: return testTag(tag)
    val place = remember(tag, key, field, takesBack) { FocusPlace(tag, key, field, takesBack) }
    SideEffect { place.onReader = onReader }
    DisposableEffect(memory, place) {
        memory.add(place)
        onDispose { memory.remove(place) }
    }
    val modifier = remember(memory, place) { place.focus.modifier { memory.focusedAt(place) } }
    return testTag(tag).then(modifier)
}

/**
 * On a text field in a sheet: in a new window, as after a turn, it has the focus again if it had it, and the on-screen keyboard
 * is open if it was. [FocusMemory] brings back nothing under a sheet, and the sheet itself knows only its title. Saved is that
 * the field had the focus, never what is in it.
 */
@Composable
fun Modifier.keepsFocusInSheet(): Modifier {
    val memory = LocalScreenKeys.current?.memory ?: return this
    val rule = rememberFocusRule()
    val place = remember { FocusPlace(tag = "", key = "", field = true, takesBack = false) }
    val typed = rememberSaveable(saver = TypedInto.Saver) { TypedInto(had = false) }
    LaunchedEffect(memory, place) {
        if (!typed.due) return@LaunchedEffect
        rule.waitUntilKnown()
        // After the sheet gave the focus to its start or its title.
        repeat(FRAMES_TO_COMPOSE) { withFrameNanos {} }
        typed.had = memory.give(place, rule) || place.focus.active
        typed.due = false
        if (typed.had && rule.reader) memory.readerComes()
    }
    val modifier = remember(memory, place) { place.focus.modifier { memory.focusedInSheet(place) } }
    val scope = rememberCoroutineScope()
    return then(modifier).onFocusChanged {
        when {
            typed.due -> Unit
            it.isFocused -> typed.had = true
            // A frame later the field is still there, and the user left it. If its window went, this is cancelled with it.
            else -> scope.launch {
                withFrameNanos {}
                typed.had = place.focus.active
            }
        }
    }
}

/**
 * Whether a field in a sheet [had] the focus. A window that goes takes the focus from the field before the field itself goes, and
 * that loss must not count: `SaveableStateHolder`, in which the shell shows its screens, gives Android its own map and saves into
 * it once more as each screen goes, after Android saved, so on a turn the last value is the one that comes back. Saved by value
 * for the same reason: a state saved as such would change after it was saved.
 */
private class TypedInto(var had: Boolean) {
    /** From a new window on until the field has it again, in which the field says no, and a second turn may come. */
    var due: Boolean = had

    companion object {
        val Saver = Saver<TypedInto, Boolean>(save = { it.had }, restore = ::TypedInto)
    }
}

/** For a screen that knows where the focus goes when one of its own controls cannot have it any more. */
@Stable
class FocusGiver internal constructor(private val memory: FocusMemory?, private val rule: FocusRule) {
    /** The screen reader is on the place [key]; a keyboard's focus the screen sees itself. */
    fun readerIsOn(key: String): Boolean = memory?.readerOn == key

    /** Gives the focus to the place [key] for a keyboard or a screen reader; false if it is not there. */
    suspend fun give(key: String): Boolean {
        if (!rule.moves) return false
        rule.waitUntilKnown()
        val given = memory?.place(key)?.let { memory.give(it, rule) } == true
        if (given && rule.reader) memory.readerComes()
        return given
    }
}

@Composable
fun rememberFocusGiver(): FocusGiver {
    val memory = LocalScreenKeys.current?.memory
    val rule = rememberFocusRule()
    return remember(memory, rule) { FocusGiver(memory, rule) }
}

/**
 * [text] as it was when the screen reader came to the control [tag], for what changes by itself, as a clock: a screen reader
 * reads the control it is on again with each change. Coming back to it says the new one.
 */
@Composable
fun heldWhileRead(tag: String, text: String): String {
    val memory = LocalScreenKeys.current?.memory
    if (memory == null || !LocalScreenReader.current) return text
    val held = remember(memory, tag) { HeldText(text) }
    if (memory.readerTag != tag) held.text = text
    return held.text
}

private class HeldText(var text: String)

/** For the rows of a screen that open another: called with the row's key ([focusPlace]) before it opens. */
@Composable
fun rememberLeaving(): (String) -> Unit {
    val memory = LocalScreenKeys.current?.memory
    val screen = LocalPaneScreen.current
    return remember(memory, screen) { { key -> memory?.leavingBy(screen, key) } }
}

/**
 * On the title of a screen: a heading, and where the focus goes when the screen opens, quietly: no stop for Tab and no
 * ring. A screen with several [part]s, as the steps of the import, gets it again with each.
 */
@Composable
fun Modifier.screenTitle(part: Any? = null): Modifier {
    val heading = semantics { heading() }
    val memory = LocalScreenKeys.current?.memory ?: return heading
    val screen = LocalPaneScreen.current
    val title = remember(screen) { ScreenTitle(screen) }
    DisposableEffect(memory, title) {
        memory.add(title)
        onDispose { memory.remove(title) }
    }
    val rule = rememberFocusRule()
    var shown by remember { mutableStateOf(part) }
    LaunchedEffect(part) {
        if (shown == part) return@LaunchedEffect
        shown = part
        if (!rule.moves) return@LaunchedEffect
        rule.waitUntilKnown()
        title.focus.request()
    }
    return heading.then(remember(title) { title.focus.modifier() }).focusable()
}

private val READER_KNOWS = 300.milliseconds
private val WENT_TOGETHER = 1.seconds

/** See `bringKeyboardBack`: after that an open keyboard is open for good; how long it may take to open, and how often it is asked. */
private val CLOSES_ITSELF = 5.seconds
private val STAYS_OPEN = 1.5.seconds
private val KEYBOARD_OPENS = 500.milliseconds
private const val KEYBOARD_ASKS = 10

/** After this a screen reader that goes somewhere was sent by the user. */
private val READER_CAME = 5.seconds

/** A list in a pane, or the row in it, is laid out a frame or two after the pane. */
private const val FRAMES_TO_COMPOSE = 5
