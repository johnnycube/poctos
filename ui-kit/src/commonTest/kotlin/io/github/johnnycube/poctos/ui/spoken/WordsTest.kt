package io.github.johnnycube.poctos.ui.spoken

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.clusterDescription
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What is said where the screen shows a short written form. */
@OptIn(ExperimentalTestApi::class)
class WordsTest {
    private fun assertSaid(expected: List<String>, words: List<@Composable () -> String>) = runComposeUiTest(testTimeout = 5.minutes) {
        var said = emptyList<String>()
        setContent { said = words.map { it() } }
        waitForIdle()
        assertEquals(expected, said)
    }

    /** The same number as is drawn: the ear and the eye must not get two. */
    @Test
    fun aUnitIsSaidAsItsName() {
        val units = mapOf(
            "0 B" to "0 bytes",
            "1 B" to "1 byte",
            "1.5 KiB" to "1.5 kibibytes",
            "12.1 MiB" to "12.1 mebibytes",
            "3.2 GiB" to "3.2 gibibytes",
            "1.0 TiB" to "1.0 tebibytes",
            "1.0 PiB" to "1.0 pebibytes",
            "2.0 kB" to "2.0 kilobytes",
            "2.0 MB" to "2.0 megabytes",
            "512.1 GB" to "512.1 gigabytes",
            "1.0 TB" to "1.0 terabytes",
            "1.0 PB" to "1.0 petabytes",
            "1000 Mbit/s" to "1000 megabits per second",
            "1 Mbit/s" to "1 megabit per second",
        )
        assertSaid(units.values.toList(), units.keys.map { { spokenAmount(it) } })
    }

    /** What is no amount stays as it is. */
    @Test
    fun anythingElseIsSaidAsItIsWritten() {
        val others = listOf("", "–", "eth0", "3.2 parsecs", "GiB", "a 3.2 GiB")
        assertSaid(others, others.map { { spokenAmount(it) } })
    }

    @Test
    fun theTimeLeftIsSaidInMinutesAndSeconds() {
        val times = mapOf(
            9.minutes + 41.seconds to "9 minutes 41 seconds",
            1.minutes + 1.seconds to "1 minute 1 second",
            10.minutes to "10 minutes",
            4.seconds to "4 seconds",
            // Rounded up as the clock is, which never shows 0:00 while the window is open.
            59.seconds + 100.milliseconds to "1 minute",
        )
        assertSaid(times.values.toList(), times.keys.map { { spokenTimeLeft(it) } })
    }

    @Test
    fun anAgeIsSaidWithoutAShortenedWord() {
        val ages = mapOf(
            59.seconds to "just now",
            1.minutes to "1 minute ago",
            5.minutes to "5 minutes ago",
            2.hours to "2 hours ago",
            41.days to "41 days ago",
        )
        assertSaid(ages.values.toList(), ages.keys.map { { spokenAgo(it) } })
        assertSaid(listOf("1 minute", "7 minutes"), listOf({ spokenMinutes(1) }, { spokenMinutes(7) }))
    }

    @Test
    fun aDotBetweenTwoPartsIsAPause() = assertEquals("control plane, 10.20.0.21", spokenLine("control plane · 10.20.0.21"))

    @Test
    fun theWriteWindowOfAClusterIsSaidInWords() {
        val badge = ClusterBadge(
            ClusterId("lab"),
            "homelab",
            RoleAdvice.ADMIN,
            listOf("os:admin"),
            writeWindowLeft = 9.minutes + 41.seconds,
        )
        val words = "Cluster homelab, admin: can reset the cluster, Write window open, 9 minutes 41 seconds left"
        assertSaid(listOf(words), listOf({ clusterDescription(badge, "tag") }))
    }

    @Test
    fun theDemoClusterIsSaidToBeTheDemo() {
        val badge = ClusterBadge(ClusterId.DEMO, "demo", RoleAdvice.MORE_THAN_READ, listOf("os:operator"), demo = true)
        assertSaid(listOf("Demo cluster demo, "), listOf({ clusterDescription(badge, "tag").take(19) }))
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config
        .let {
            it.getOrNull(SemanticsProperties.Text)?.joinToString() to
                it.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        }

    /** The words are beside the drawn text, and a machine's own characters stay marked in them. */
    @Test
    fun whatIsDrawnStays() = runComposeUiTest(testTimeout = 5.minutes) {
        setContent {
            PoctosTheme {
                Column {
                    Text("5 min ago", Modifier.testTag("plain").spokenAs("5 minutes ago"))
                    UntrustedText("a\u0007 · b", Modifier.testTag("untrusted"), spoken = "a\u0007, b")
                    UntrustedText("a", Modifier.testTag("as drawn"))
                }
            }
        }
        assertEquals("5 min ago" to "5 minutes ago", node("plain"))
        assertEquals("a‹U+0007› · b" to "a‹U+0007›, b", node("untrusted"))
        assertEquals("a" to null, node("as drawn"))
    }
}
