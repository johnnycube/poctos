package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.load_denied
import io.github.johnnycube.poctos.feature.machines.resources.load_error
import io.github.johnnycube.poctos.feature.machines.resources.load_failed
import io.github.johnnycube.poctos.feature.machines.resources.load_rejected
import io.github.johnnycube.poctos.feature.machines.resources.refresh_denied
import io.github.johnnycube.poctos.feature.machines.resources.refresh_done
import io.github.johnnycube.poctos.feature.machines.resources.refresh_error
import io.github.johnnycube.poctos.feature.machines.resources.refresh_failed
import io.github.johnnycube.poctos.feature.machines.resources.refresh_rejected
import io.github.johnnycube.poctos.ui.spoken.Announcer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/** The refreshes of a screen that the user asked for; those of "Every 30 s" are not among them and say nothing. */
@Stable
internal class AskedRefresh {
    private var after by mutableStateOf<Int?>(null)
    private var progressDue = false

    /** One runs, or is about to: its progress may be said. */
    val pending: Boolean get() = after != null

    /** Whether its progress is still to be said; asked once. */
    fun saysProgress(): Boolean = progressDue.also { progressDue = false }

    /** Asked when the screen had [answers]: the next one is this refresh's, however long it takes to begin. */
    fun ask(answers: Int) {
        after = answers
        progressDue = true
    }

    /** Whether the answer number [answers] is what the user waited for; asked once. */
    fun answeredBy(answers: Int): Boolean {
        val asked = after ?: return false
        if (answers <= asked) return false
        after = null
        return true
    }
}

/**
 * What the last answer of a screen comes to: [key] tells two apart, [sentence] says it when it changed, null for nothing. A
 * [failed] one is said again to who asked again. [firstLoad] says it of a screen that never had an answer.
 */
internal data class Verdict(val key: String, val sentence: String?, val failed: Boolean = false, val firstLoad: String? = null)

/**
 * Which changes are news: each one once, but a cluster in which something comes and goes must not talk at every poll. Two
 * changes within [WINDOW] answers are said as they come, as a machine that restarts makes them; after these only what
 * stayed the same for [STEADY] answers. So what lasts is always said, and what flaps is said twice in five minutes. Who
 * asks for a refresh hears of every change since the last sentence: the damping is for polls.
 */
internal class News {
    private var known: String? = null
    private var candidate: String? = null
    private var stayed = 0
    private var count = 0
    private val saidAt = ArrayDeque<Int>()

    /** Takes the next answer, [asked] for by the user or a poll's. The first one is what the user came to read, and no news. */
    fun isNews(key: String, asked: Boolean = false): Boolean {
        count++
        val before = known
        if (before == null || key == before) {
            known = key
            candidate = null
            return false
        }
        stayed = if (key == candidate) stayed + 1 else 1
        candidate = key
        while (saidAt.isNotEmpty() && count - saidAt.first() >= WINDOW) saidAt.removeFirst()
        if (!asked && saidAt.size >= 2 && stayed < STEADY) return false
        known = key
        candidate = null
        saidAt += count
        return true
    }

    private companion object {
        const val WINDOW = 10
        const val STEADY = 3
    }
}

/**
 * Says that a refresh the user asked for goes on, with [progress], once it took longer than [SLOW]; and what a refresh
 * brought, in one sentence at most: a [verdict] that differs from the one before ([News]), whoever
 * refreshed, as a machine that stopped answering; else, only when the user asked, that it is done. The first answer of a
 * visit is what the user came to read, so it is not said, unless it is a failure that ends the first load: "Loading" was said,
 * and nothing would follow. A poll that finds nothing new is silent. [answers] counts the
 * refreshes that ended, so a refresh is never called done before it began.
 */
@Composable
internal fun RefreshAnswer(refresh: AskedRefresh, announcer: Announcer, busy: Boolean, answers: Int, verdict: Verdict, progress: String) {
    val goesOn by rememberUpdatedState(progress)
    val waitedFor = busy && refresh.pending
    LaunchedEffect(refresh, announcer, waitedFor) {
        if (!waitedFor) return@LaunchedEffect
        delay(SLOW)
        if (refresh.saysProgress()) announcer.say(goesOn)
    }
    val done by rememberUpdatedState(stringResource(Res.string.refresh_done))
    val now by rememberUpdatedState(Triple(busy, answers, verdict))
    // Not after Back or a turn, where the failure stood on the screen before.
    var loadsFirst by remember { mutableStateOf(answers == 0) }
    LaunchedEffect(refresh, announcer) {
        val news = News()
        snapshotFlow { now }.filter { (runs) -> !runs }.distinctUntilChangedBy { (_, number) -> number }.collect { (_, number, last) ->
            val asked = refresh.answeredBy(number)
            val changed = news.isNews(last.key, asked)
            val ended = loadsFirst && number > 0
            if (ended) loadsFirst = false
            when {
                changed && last.sentence != null -> announcer.say(last.sentence)
                asked -> announcer.say(last.sentence.takeIf { last.failed } ?: done)
                ended && last.firstLoad != null -> announcer.say(last.firstLoad)
            }
        }
    }
}

/** A refresh that brought nothing but [failure]: whether nobody answered or it was refused. The failure itself is on the screen. */
@Composable
internal fun failedVerdict(failure: TalosFailure): Verdict {
    val (sentence, firstLoad) = when {
        failure.isConnectivity -> Res.string.refresh_failed to Res.string.load_failed
        failure is TalosFailure.PermissionDenied -> Res.string.refresh_denied to Res.string.load_denied
        failure == TalosFailure.Unauthenticated -> Res.string.refresh_rejected to Res.string.load_rejected
        else -> Res.string.refresh_error to Res.string.load_error
    }
    return Verdict("failed ${sentence.key}", stringResource(sentence), failed = true, firstLoad = stringResource(firstLoad))
}

/**
 * Of a screen with several parts: null as soon as one answered, else the failure that says most, a refusal over no answer. A node
 * whose Talos does not have the resource did answer.
 */
internal fun List<Outcome<*>>.failureOfAll(): TalosFailure? {
    val failures = map { part -> part.failureOrNull()?.takeIf { it !is TalosFailure.UnknownResourceType } ?: return null }
    return failures.firstOrNull { !it.isConnectivity } ?: failures.firstOrNull()
}

/** As long as the progress line waits before it shows. */
private val SLOW = 400.milliseconds
