package io.github.johnnycube.poctos.ui.spoken

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.johnnycube.poctos.ui.activity.ActivityBarHeight
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Test tag of what an [AnnouncerHost] says, while it says it. */
const val ANNOUNCEMENT_TAG: String = "announcement"

/**
 * One sentence for a screen reader, when something changed that only shows elsewhere on the screen. For a change the
 * user should know of or asked for, once: never for what comes back every 30 seconds, as a screen reader that talks
 * all the time is as little use as one that says nothing. Nothing a machine said beyond a name, and no line of a log.
 */
@Stable
class Announcer {
    internal var said by mutableStateOf<Said?>(null)

    fun say(sentence: String) {
        said = Said(sentence)
    }
}

/** Each time it is said another one, also with the same words. */
internal class Said(val sentence: String)

@Composable
fun rememberAnnouncer(): Announcer = remember { Announcer() }

/**
 * Where [announcer] speaks: a live region that exists only while its sentence is said, takes no room and draws nothing.
 * Polite, so it waits for what is being read. It goes by itself, so it is no stop on the way through the screen.
 */
@Composable
fun AnnouncerHost(announcer: Announcer) {
    // What it still says goes with it, or it would come again with the next host.
    DisposableEffect(announcer) { onDispose { announcer.said = null } }
    val said = announcer.said ?: return
    // A node of its own for each: of words that stay a screen reader says nothing.
    key(said) { SaidOnce(said.sentence, onSaid = { announcer.said = null }) }
}

@Composable
private fun SaidOnce(sentence: String, onSaid: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(SAID_AFTER)
        onSaid()
    }
    Box(
        Modifier
            .zIndex(1f)
            // A screen reader leaves out what has no size, so it has one dp, drawn over what is beside it; and what is covered,
            // so it is below the progress bar of a header that may stand right above.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(0, 0) { placeable.place(0, ActivityBarHeight.roundToPx()) }
            }
            .clearAndSetSemantics {
                testTag = ANNOUNCEMENT_TAG
                contentDescription = sentence
                liveRegion = LiveRegionMode.Polite
            }
            .size(1.dp),
    )
}

/** Long enough for a screen reader that looks for changes every 100 ms to take it up. */
private val SAID_AFTER = 3.seconds
