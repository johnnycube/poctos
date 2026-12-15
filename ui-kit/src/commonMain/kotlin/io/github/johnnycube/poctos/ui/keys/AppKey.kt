package io.github.johnnycube.poctos.ui.keys

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.key_back
import io.github.johnnycube.poctos.ui.resources.key_cluster
import io.github.johnnycube.poctos.ui.resources.key_filter
import io.github.johnnycube.poctos.ui.resources.key_next_machine
import io.github.johnnycube.poctos.ui.resources.key_previous_machine
import io.github.johnnycube.poctos.ui.resources.key_refresh
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Every key of poctos's own, the one list behind what a key does ([ScreenKeys]), Android's overview of the shortcuts and
 * the guide's page (spec, "Keys"). `/`, Esc and Ctrl with 1 to 9 are pock8s's. What every app has (Tab, Enter, the arrow keys
 * between controls) is not listed.
 *
 * None may start, confirm or shorten a reboot, a shutdown or a removal, open the write window or pass the lock: a new
 * key here needs its place in the spec's table first. `KeysTest` pins the list.
 */
enum class AppKey(
    val key: Key,
    private val label: StringResource,
    val ctrl: Boolean = false,
    /** The character decides where there is one: `/` is on another key, or takes Shift, on many layouts. */
    val character: Char? = null,
    /** The cluster a key opens, counted from 1 in the order of the rail and of Home; 0 for every other key. */
    val cluster: Int = 0,
) {
    FILTER(Key.Slash, Res.string.key_filter, character = '/'),
    REFRESH(Key.R, Res.string.key_refresh, ctrl = true),
    PREVIOUS_MACHINE(Key.DirectionUp, Res.string.key_previous_machine),
    NEXT_MACHINE(Key.DirectionDown, Res.string.key_next_machine),
    CLUSTER_1(Key.One, Res.string.key_cluster, ctrl = true, cluster = 1),
    CLUSTER_2(Key.Two, Res.string.key_cluster, ctrl = true, cluster = 2),
    CLUSTER_3(Key.Three, Res.string.key_cluster, ctrl = true, cluster = 3),
    CLUSTER_4(Key.Four, Res.string.key_cluster, ctrl = true, cluster = 4),
    CLUSTER_5(Key.Five, Res.string.key_cluster, ctrl = true, cluster = 5),
    CLUSTER_6(Key.Six, Res.string.key_cluster, ctrl = true, cluster = 6),
    CLUSTER_7(Key.Seven, Res.string.key_cluster, ctrl = true, cluster = 7),
    CLUSTER_8(Key.Eight, Res.string.key_cluster, ctrl = true, cluster = 8),
    CLUSTER_9(Key.Nine, Res.string.key_cluster, ctrl = true, cluster = 9),
    BACK(Key.Escape, Res.string.key_back),
    ;

    /** What the key does, in words. Never a cluster's name: Android draws the overview outside poctos's window. */
    @Composable
    fun label(): String = if (cluster > 0) stringResource(label, cluster) else stringResource(label)

    /** Whether [event] is this key, pressed or let go. */
    fun matches(event: KeyEvent): Boolean {
        if (event.isAltPressed || event.isMetaPressed || event.isCtrlPressed != ctrl) return false
        val typed = event.utf16CodePoint
        // The key itself is the fallback for a keyboard that reports no character (0). A dead key reports its accent as
        // a negative number: it is a character to come, and not the one the key has on another layout.
        return if (character != null && typed != 0) typed == character.code else event.key == key
    }

    companion object {
        val clusters: List<AppKey> = entries.filter { it.cluster > 0 }

        fun of(event: KeyEvent): AppKey? = entries.firstOrNull { it.matches(event) }
    }
}
