package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.refresh_done
import io.github.johnnycube.poctos.feature.machines.resources.refresh_failed
import io.github.johnnycube.poctos.ui.spoken.Announcer
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.stringResource

/** The refreshes of a screen that the user asked for; those of "Every 30 s" are not among them and say nothing. */
@Stable
internal class AskedRefresh {
    private var asked by mutableIntStateOf(0)
    private var answered by mutableIntStateOf(0)

    /** One runs, or is about to: its progress may be said. */
    val pending: Boolean get() = asked != answered

    fun ask() {
        asked++
    }

    fun answer() {
        answered = asked
    }
}

/** What the last answer of a screen comes to: [key] tells two apart, [sentence] says it when it changed, null for nothing. */
internal data class Verdict(val key: String, val sentence: String?)

/**
 * Says what a refresh brought, in one sentence at most: a [verdict] that differs from the one before, whoever refreshed, as
 * a machine that stopped answering; else, only when the user asked, that it is done. The first answer of a visit is what
 * the user came to read, so it is not said; a poll that finds nothing new is silent.
 */
@Composable
internal fun RefreshAnswer(refresh: AskedRefresh, announcer: Announcer, busy: Boolean, verdict: Verdict) {
    val done by rememberUpdatedState(stringResource(Res.string.refresh_done))
    val now by rememberUpdatedState(busy to verdict)
    LaunchedEffect(refresh, announcer) {
        var known: String? = null
        snapshotFlow { Triple(now.first, now.second, refresh.pending) }.collectLatest { (runs, last, pending) ->
            if (runs) return@collectLatest
            // A refresh just asked for may not have begun; it ends this wait when it does.
            if (pending) delay(BEGINS_WITHIN)
            val changed = known != null && known != last.key
            known = last.key
            when {
                changed && last.sentence != null -> announcer.say(last.sentence)
                pending -> announcer.say(last.sentence.takeIf { last.key == FAILED } ?: done)
            }
            if (pending) refresh.answer()
        }
    }
}

/** A refresh that got no answer; the failure itself is on the screen. */
@Composable
internal fun failedVerdict(): Verdict = Verdict(FAILED, stringResource(Res.string.refresh_failed))

private const val FAILED = "failed"
private val BEGINS_WITHIN = 300.milliseconds
