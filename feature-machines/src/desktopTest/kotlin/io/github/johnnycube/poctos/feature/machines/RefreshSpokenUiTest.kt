package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.EtcdDetail
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.spoken.ANNOUNCEMENT_TAG
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a refresh says to a screen reader that is elsewhere: a health that changed, once, whoever refreshed; that it is
 * done, only to who asked; and nothing at a poll that finds the same.
 */
@OptIn(ExperimentalTestApi::class)
class RefreshSpokenUiTest {
    private val healthy = MachineSamples.membersHealthy
    private val silent = healthy.copy(
        rows = healthy.rows.dropLast(1) + healthy.rows.last().copy(status = NodeStatus.Failed(TalosFailure.Timeout)),
    )
    private var members by mutableStateOf(healthy)

    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    /** Everything polite that is there now: what TalkBack would say when it came. */
    private fun ComposeUiTest.polite(): List<String> = onRoot(useUnmergedTree = true).fetchSemanticsNode().all()
        .filter { it.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite }
        .map { it.words() }

    private fun SemanticsNode.words(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    private fun ComposeUiTest.said(): List<String> =
        onAllNodesWithTag(ANNOUNCEMENT_TAG).fetchSemanticsNodes().map { it.words() }

    private fun ComposeUiTest.refreshTo(next: MembersState): List<String> {
        members = members.copy(refreshing = true)
        mainClock.advanceTimeBy(500)
        val during = polite()
        members = next.copy(answers = members.answers + 1)
        mainClock.advanceTimeBy(1_000)
        return (during + said()).distinct()
    }

    private fun shown(block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width = 400, height = 900) {
        mainClock.autoAdvance = false
        setContent { PoctosTheme { MembersScreen(members, {}) } }
        mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList(), said(), "the first answer is read, not said")
        block()
    }

    @Test
    fun aPollSaysOnlyWhatChangedAndOnce() = shown {
        assertEquals(emptyList(), refreshTo(healthy))
        assertEquals(listOf("Cluster health: Unknown, 3 of 4 machines ready"), refreshTo(silent))
        mainClock.advanceTimeBy(30_000)
        assertEquals(emptyList(), refreshTo(silent))
        assertEquals(listOf("Cluster health: Ready, 4 of 4 machines ready"), refreshTo(healthy))
    }

    @Test
    fun aRefreshByHandSaysThatItIsDone() = shown {
        onNodeWithTag(MembersTags.REFRESH).performClick()
        assertEquals("Refreshed", refreshTo(healthy).last())
        mainClock.advanceTimeBy(30_000)
        onNodeWithTag(MembersTags.REFRESH).performClick()
        assertEquals("The refresh got no answer", refreshTo(healthy.copy(failure = TalosFailure.Timeout)).last())
    }

    /** Of a bar TalkBack says nothing when it appears, live region or not: the sentence is one of its own. */
    @Test
    fun aSlowRefreshByHandIsSaidOnceWithItsProgress() = shown {
        onNodeWithTag(MembersTags.REFRESH).performClick()
        members = members.copy(refreshing = true)
        mainClock.advanceTimeBy(300)
        assertEquals(emptyList(), said(), "a fast one would be over")
        mainClock.advanceTimeBy(300)
        assertEquals(listOf("Refreshing the machines"), said())
        mainClock.advanceTimeBy(4_000)
        // Asked in two steps, as when the endpoint is tried again.
        members = members.copy(refreshing = false)
        mainClock.advanceTimeBy(100)
        members = members.copy(refreshing = true)
        mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList(), said(), "once for a tap")
        assertEquals("Refreshed", refreshTo(healthy).last())
    }

    @Test
    fun aSlowPollSaysNothingOfItsProgress() = shown {
        members = members.copy(refreshing = true)
        mainClock.advanceTimeBy(5_000)
        assertEquals(emptyList(), said() + polite())
    }

    /** Asking begins after the vault was read, which can take longer than any wait: done is said of an answer alone. */
    @Test
    fun doneIsSaidOfAnAnswerAndNotBeforeItBegan() = shown {
        onNodeWithTag(MembersTags.REFRESH).performClick()
        mainClock.advanceTimeBy(5_000)
        assertEquals(emptyList(), said())
        assertEquals("Refreshed", refreshTo(healthy).last())
    }

    /** A cluster that warns already has news too: the machine that went silent, and the next one. */
    @Test
    fun eachMachineThatGoesSilentIsSaid() {
        val warned = healthy.copy(
            rows = healthy.rows.dropLast(1) + healthy.rows.last().copy(
                status = MachineSamples.members.rows.first { it.member.hostname == "talos-worker-2" }.status,
            ),
        )
        members = warned
        shown {
            fun silent(count: Int) = warned.copy(
                rows = warned.rows.take(count).map { it.copy(status = NodeStatus.Failed(TalosFailure.Timeout)) } + warned.rows.drop(count),
            )
            assertEquals(1, refreshTo(silent(1)).size)
            mainClock.advanceTimeBy(30_000)
            assertEquals(emptyList(), refreshTo(silent(1)))
            assertEquals(1, refreshTo(silent(2)).size)
            mainClock.advanceTimeBy(30_000)
            assertEquals(emptyList(), refreshTo(silent(2)))
        }
    }

    private fun spokenAfterARefreshOf(content: @Composable (refreshing: Boolean, answers: Int) -> Unit, tag: String): List<String> {
        var said = emptyList<String>()
        runDesktopComposeUiTest(width = 400, height = 900) {
            mainClock.autoAdvance = false
            var refreshing by mutableStateOf(false)
            var answers by mutableStateOf(1)
            setContent { PoctosTheme { content(refreshing, answers) } }
            mainClock.advanceTimeBy(1_000)
            onNodeWithTag(tag).performClick()
            refreshing = true
            mainClock.advanceTimeBy(100)
            refreshing = false
            answers = 2
            mainClock.advanceTimeBy(1_000)
            said = said()
        }
        return said
    }

    private fun spokenAfterLoading(content: @Composable (loading: Boolean, answers: Int) -> Unit): List<String> {
        val said = mutableListOf<String>()
        runDesktopComposeUiTest(width = 400, height = 900) {
            mainClock.autoAdvance = false
            var loading by mutableStateOf(true)
            var answers by mutableStateOf(0)
            var shown by mutableStateOf(true)
            setContent { PoctosTheme { if (shown) content(loading, answers) } }
            mainClock.advanceTimeBy(1_000)
            said += said()
            loading = false
            answers = 1
            mainClock.advanceTimeBy(1_000)
            said += said()
            mainClock.advanceTimeBy(5_000)
            // Another screen came over it, and Back shows the same failure again: that is no news.
            shown = false
            mainClock.advanceTimeBy(100)
            shown = true
            mainClock.advanceTimeBy(1_000)
            said += said()
        }
        return said
    }

    /** "Loading this machine", and then nothing: the failure is what the user waits for, so it is said, once. */
    @Test
    fun aFirstLoadThatFailsIsSaidOnce() {
        for ((failure, sentence) in listOf(
            TalosFailure.PermissionDenied("not authorized") to "Loading was refused: the certificate's roles do not allow it",
            TalosFailure.Unauthenticated to "Loading was refused: the node rejected the client certificate",
            TalosFailure.Protocol("not a list") to "Loading failed",
            TalosFailure.Timeout to "Loading got no answer",
        )) {
            val no = Outcome.Failure(failure)
            val down = MachineDetail(no, no, no, no, no, EtcdDetail(no, no))
            val screens = listOf<@Composable (Boolean, Int) -> Unit>(
                { loads, answers ->
                    val list = if (loads) MachineSamples.membersLoading else MembersState(loading = false, failure = failure)
                    MembersScreen(list.copy(answers = answers), {})
                },
                { loads, answers ->
                    val machine = MachineSamples.controlPlane.copy(loading = loads, detail = down.takeIf { !loads }, answers = answers)
                    MachineScreen(machine, {})
                },
                { loads, answers ->
                    val disks = MachineSamples.disks.copy(
                        loading = loads,
                        content = null,
                        failure = failure.takeIf {
                            !loads
                        },
                        answers = answers,
                    )
                    AreaScreen(disks, {})
                },
            )
            screens.forEachIndexed { index, screen -> assertEquals(listOf(sentence), spokenAfterLoading(screen), "screen $index") }
        }
    }

    /** The answer itself is what the user came to read. */
    @Test
    fun aFirstLoadThatSucceedsSaysNothing() {
        assertEquals(
            emptyList(),
            spokenAfterLoading { loads, answers ->
                MembersScreen((if (loads) MachineSamples.membersLoading else healthy).copy(answers = answers), {})
            },
        )
    }

    /** Every part was refused for the role: that is an answer, and no refresh that went well either. */
    @Test
    fun aRefusalIsSaidAsOne() {
        val sample = MachineSamples.controlPlane
        for ((failure, sentence) in listOf(
            TalosFailure.PermissionDenied("not authorized") to "The refresh was refused: the certificate's roles do not allow it",
            TalosFailure.Unauthenticated to "The refresh was refused: the node rejected the client certificate",
            TalosFailure.Protocol("not a list") to "The refresh failed",
            TalosFailure.Timeout to "The refresh got no answer",
        )) {
            val no = Outcome.Failure(failure)
            val detail = MachineDetail(no, no, no, no, no, EtcdDetail(no, no))
            val machine = sample.copy(detail = detail)
            assertEquals(
                listOf(sentence),
                spokenAfterARefreshOf({ runs, answers ->
                    MachineScreen(machine.copy(refreshing = runs, answers = answers), {})
                }, MachineTags.REFRESH),
            )
            val disks = MachineSamples.disks.copy(content = AreaContent.Disks(no))
            assertEquals(
                listOf(sentence),
                spokenAfterARefreshOf({ runs, answers ->
                    AreaScreen(disks.copy(refreshing = runs, answers = answers), {})
                }, AreaTags.REFRESH),
            )
            val list = healthy.copy(failure = failure)
            assertEquals(
                listOf(sentence),
                spokenAfterARefreshOf({ runs, answers ->
                    MembersScreen(list.copy(refreshing = runs, answers = answers), {})
                }, MembersTags.REFRESH),
            )
        }
    }

    /** A part that was refused says more than one that timed out, wherever it stands; one part that answered is no failure. */
    @Test
    fun ofMixedFailuresTheRefusalCounts() {
        val silent = Outcome.Failure(TalosFailure.Timeout)
        val refused = Outcome.Failure(TalosFailure.PermissionDenied("not authorized"))
        assertEquals(refused.failure, listOf(silent, refused, silent).failureOfAll())
        assertEquals(refused.failure, listOf(refused, silent).failureOfAll())
        assertEquals(silent.failure, listOf(silent, silent).failureOfAll())
        assertEquals(null, listOf(refused, Outcome.Success(1), silent).failureOfAll())
    }

    /** A Talos without the area's type answered, and the area says what it lacks: nothing failed. */
    @Test
    fun aTypeTheNodeDoesNotHaveIsAnAnswer() {
        val mounts = MachineSamples.mounts.copy(
            content = AreaContent.Mounts(Outcome.Failure(TalosFailure.UnknownResourceType("MountStatuses"))),
        )
        assertEquals(
            listOf("Refreshed"),
            spokenAfterARefreshOf({ runs, answers -> AreaScreen(mounts.copy(refreshing = runs, answers = answers), {}) }, AreaTags.REFRESH),
        )
    }

    /** What lasts is always said; what comes and goes is said twice in ten answers, five minutes of "Every 30 s". */
    @Test
    fun aMachineThatFlapsDoesNotTalkAllTheTime() {
        val news = News()
        assertFalse(news.isNews("ready"))
        val flapping = (1..40).map { if (it % 2 == 1) "silent" else "ready" }.count(news::isNews)
        assertTrue(flapping in 2..8, "$flapping of 40")
        val lasting = News()
        listOf("ready", "silent", "ready").forEach(lasting::isNews)
        assertEquals(listOf(false, false, true, false), List(4) { lasting.isNews("silent") })
    }

    /** The damping is for polls: who asks while a machine that came and went is silent must not hear that all is done. */
    @Test
    fun whoAsksHearsWhatChangedSinceTheLastSentence() = shown {
        refreshTo(silent)
        refreshTo(healthy)
        mainClock.advanceTimeBy(30_000)
        assertEquals(emptyList(), refreshTo(silent), "a poll, damped")
        onNodeWithTag(MembersTags.REFRESH).performClick()
        assertEquals("Cluster health: Unknown, 3 of 4 machines ready", refreshTo(silent).last())
        mainClock.advanceTimeBy(30_000)
        onNodeWithTag(MembersTags.REFRESH).performClick()
        assertEquals("Refreshed", refreshTo(silent).last())
    }

    /** It still answers, so it is not among the silent ones, and the cluster warned already. */
    @Test
    fun aSecondMachineThatIsNoLongerReadyIsSaid() {
        val notReady = MachineSamples.members.rows.first { it.member.hostname == "talos-worker-2" }.status
        fun warned(count: Int) =
            healthy.copy(rows = healthy.rows.dropLast(count) + healthy.rows.takeLast(count).map { it.copy(status = notReady) })
        members = warned(1)
        shown {
            assertEquals(warned(1).health?.state, warned(2).health?.state)
            assertEquals(1, refreshTo(warned(2)).size)
            mainClock.advanceTimeBy(30_000)
            assertEquals(emptyList(), refreshTo(warned(2)))
        }
    }

    /** Beside a machine that comes and goes at every poll nothing ever stands for three answers; what lasts is said still. */
    @Test
    fun whatLastsIsSaidBesideAMachineThatFlaps() {
        val waits = (0..40).map { gone ->
            val news = News()
            val said = (0..80).filter { answer ->
                val lost = listOfNotNull("lasting".takeIf { answer >= gone + 1 }, "flapping".takeIf { answer % 2 == 1 })
                news.isNews(lost.toString())
            }
            said.first { it >= gone + 1 } - (gone + 1)
        }
        assertEquals(8, waits.max(), "answers after the first one without it: $waits")
    }
}
