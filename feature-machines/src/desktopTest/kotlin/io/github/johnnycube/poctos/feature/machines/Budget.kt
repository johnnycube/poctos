package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import java.lang.management.ManagementFactory
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Performance budgets that hold on a machine busy with other builds. A fixed limit in seconds measures the machine as
 * much as the code (a load average of 40 on 16 cores doubled and tripled it), so a budget test here asserts three
 * things that do not depend on how fast the machine is:
 *
 * 1. **Structure**: how many items the lazy list composed ([composedCount]). A list that composes every row fails
 *    this on any machine, however fast.
 * 2. **A ratio**: the CPU time of the scripted work on the big input against the same script on a small one, measured
 *    in the same JVM a moment apart ([assertScalesLikeReference]). Load slows both alike; work proportional to the
 *    input does not cancel out.
 * 3. **A generous ceiling** ([CEILING]) that only a hang or a gross regression reaches.
 *
 * Time is the CPU time of the JVM's Java threads ([threadCpu]), not of the whole process: the JIT and the garbage
 * collector are not what the test is about, and they take longer under load. [bestOf] takes the fastest of two runs,
 * which drops a run that paid for the JIT or was descheduled. Two, not more, because a Compose test body is cut off
 * after a minute of wall time and a loaded machine needs several seconds per run.
 */
internal object Budget {
    /** The most any budget test may take in CPU time, whatever the ratio says. A quiet laptop needs under a tenth of it. */
    val CEILING: Duration = 60.seconds

    /**
     * CPU time of the JVM's Java threads while [block] runs: the test thread and whatever other threads Compose
     * composes and draws on, but not the JIT compiler and the garbage collector, which the JVM does not list. A thread
     * that ends during [block] is not counted, which the test dispatcher's threads do not do.
     */
    inline fun threadCpu(block: () -> Unit): Duration {
        val before = javaThreadCpu()
        block()
        val after = javaThreadCpu()
        return after.entries.sumOf { (id, cpu) -> cpu - (before[id] ?: 0L) }.nanoseconds
    }

    fun javaThreadCpu(): Map<Long, Long> {
        val threads = ManagementFactory.getThreadMXBean()
        return threads.allThreadIds.associateWith { threads.getThreadCpuTime(it) }.filterValues { it >= 0 }
    }

    /** The fastest of [runs] runs of [block]; [between] runs before each of them and is not counted. */
    inline fun bestOf(runs: Int = 2, between: () -> Unit = {}, block: () -> Unit): Duration {
        var best = Duration.INFINITE
        repeat(runs) {
            between()
            val took = threadCpu(block)
            if (took < best) best = took
        }
        return best
    }

    /**
     * Fails when [measured] is more than [maxRatio] times [reference], or above [ceiling]. [reference] is the same
     * script on an input a few times smaller, so for work that does not grow with the input the ratio is about 1 and
     * for work proportional to the input it is the size factor. A reference under [FLOOR] counts as [FLOOR], so a
     * reference too fast to measure cannot make the ratio meaningless.
     */
    fun assertScalesLikeReference(
        what: String,
        reference: Duration,
        measured: Duration,
        maxRatio: Double,
        ceiling: Duration = CEILING,
    ) {
        val base = maxOf(reference, FLOOR)
        val ratio = measured / base
        println("BUDGET $what: reference=$reference measured=$measured ratio=${"%.2f".format(ratio)} limit=$maxRatio")
        assertTrue(
            ratio <= maxRatio,
            "$what: $measured of CPU is ${"%.1f".format(ratio)} times the $reference of the small input (limit $maxRatio)",
        )
        assertTrue(measured < ceiling, "$what took $measured of CPU, over the ceiling of $ceiling")
    }

    fun hasTestTagStartingWith(prefix: String): SemanticsMatcher =
        SemanticsMatcher("test tag starts with $prefix") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true }

    private val FLOOR: Duration = 50.milliseconds
}

/** How many nodes in the semantics tree have a test tag starting with [prefix]: the items a lazy list has composed. */
fun SemanticsNodeInteractionsProvider.composedCount(prefix: String): Int =
    onAllNodes(Budget.hasTestTagStartingWith(prefix)).fetchSemanticsNodes().size

/**
 * Asserts that a lazy list composed some of its [total] items, but fewer than [max]: the items on screen only. None at
 * all fails as well, so a tag [prefix] that matches nothing cannot pass the check.
 */
fun SemanticsNodeInteractionsProvider.assertComposesOnScreenOnly(prefix: String, total: Int, max: Int = 100) {
    val composed = composedCount(prefix)
    check(composed > 0) { "no item with a test tag starting with \"$prefix\" was composed; is the tag right?" }
    check(composed < max) { "a lazy list composes the items on screen only, not $composed of $total" }
}
