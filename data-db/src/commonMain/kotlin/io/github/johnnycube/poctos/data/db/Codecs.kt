package io.github.johnnycube.poctos.data.db

import kotlin.time.Instant

/**
 * Column encodings shared by the adapters. Decoding never throws: a value this version does not know falls back to the
 * safest reading, so an odd row shows up as an unknown value instead of a crash on start.
 */
internal object Codecs {
    private const val NANOS_PER_SECOND = 1_000_000_000L

    /** Epoch nanoseconds keep an [Instant] exact through a round trip and fit a Long until the year 2262. */
    fun nanos(instant: Instant): Long = instant.epochSeconds * NANOS_PER_SECOND + instant.nanosecondsOfSecond

    fun instant(nanos: Long): Instant =
        Instant.fromEpochSeconds(nanos.floorDiv(NANOS_PER_SECOND), nanos.mod(NANOS_PER_SECOND).toInt())

    inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    fun list(values: List<String>): String {
        require(values.none { '\n' in it }) { "a list value contains a newline" }
        return values.joinToString("\n")
    }

    fun list(column: String): List<String> = if (column.isEmpty()) emptyList() else column.split('\n')
}
