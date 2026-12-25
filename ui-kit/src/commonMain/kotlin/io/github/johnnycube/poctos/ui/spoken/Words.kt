package io.github.johnnycube.poctos.ui.spoken

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.spoken_bytes
import io.github.johnnycube.poctos.ui.resources.spoken_gibibytes
import io.github.johnnycube.poctos.ui.resources.spoken_gigabytes
import io.github.johnnycube.poctos.ui.resources.spoken_kibibytes
import io.github.johnnycube.poctos.ui.resources.spoken_kilobytes
import io.github.johnnycube.poctos.ui.resources.spoken_mebibytes
import io.github.johnnycube.poctos.ui.resources.spoken_megabits
import io.github.johnnycube.poctos.ui.resources.spoken_megabytes
import io.github.johnnycube.poctos.ui.resources.spoken_minutes
import io.github.johnnycube.poctos.ui.resources.spoken_minutes_ago
import io.github.johnnycube.poctos.ui.resources.spoken_pebibytes
import io.github.johnnycube.poctos.ui.resources.spoken_petabytes
import io.github.johnnycube.poctos.ui.resources.spoken_seconds
import io.github.johnnycube.poctos.ui.resources.spoken_tebibytes
import io.github.johnnycube.poctos.ui.resources.spoken_terabytes
import io.github.johnnycube.poctos.ui.time.ageAgo
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource
import kotlin.time.Duration

/*
 * What a screen reader says where the screen shows a short written form: "3.2 GiB", "9:41", "5 min ago", "a · b". The drawn
 * text stays as it is; these words go beside it as the description.
 */

/** Says [words] in place of the drawn text. For the app's own text; a machine's goes through `UntrustedText`. */
fun Modifier.spokenAs(words: String): Modifier = semantics { contentDescription = words }

/** [written] is a number and its unit as the screen shows them: "3.2 GiB" is said "3.2 gibibytes". Anything else stays. */
@Composable
fun spokenAmount(written: String): String {
    val number = written.substringBefore(' ')
    val words = Units[written.substringAfter(' ', "")]
    if (words == null || number.toDoubleOrNull() == null) return written
    // "1.0 gibibytes": only the whole number one is a singular.
    return pluralStringResource(words, if (number == "1") 1 else 2, number)
}

/** The time a write window has left, rounded up as its clock is: "9 minutes 41 seconds", "10 minutes". */
@Composable
fun spokenTimeLeft(left: Duration): String {
    val seconds = (left.inWholeMilliseconds + 999) / 1000
    val parts = mutableListOf<String>()
    if (seconds >= MINUTE) parts += spokenMinutes(seconds / MINUTE)
    if (seconds % MINUTE != 0L || seconds == 0L) {
        val rest = (seconds % MINUTE).toInt()
        parts += pluralStringResource(Res.plurals.spoken_seconds, rest, rest)
    }
    return parts.joinToString(" ")
}

@Composable
fun spokenMinutes(minutes: Long): String = pluralStringResource(Res.plurals.spoken_minutes, minutes.toInt(), minutes.toInt())

/** [ageAgo] with its one short form in full: "5 minutes ago". */
@Composable
fun spokenAgo(age: Duration): String {
    val minutes = age.inWholeMinutes.toInt()
    if (minutes !in 1 until MINUTES_OF_AN_HOUR) return ageAgo(age)
    return pluralStringResource(Res.plurals.spoken_minutes_ago, minutes, minutes)
}

/** The parts of a line that dots keep apart on the screen, with the pause of a comma. */
fun spokenLine(line: String): String = line.replace(" · ", ", ")

private const val MINUTE = 60L
private const val MINUTES_OF_AN_HOUR = 60

private val Units: Map<String, PluralStringResource> = mapOf(
    "B" to Res.plurals.spoken_bytes,
    "KiB" to Res.plurals.spoken_kibibytes,
    "MiB" to Res.plurals.spoken_mebibytes,
    "GiB" to Res.plurals.spoken_gibibytes,
    "TiB" to Res.plurals.spoken_tebibytes,
    "PiB" to Res.plurals.spoken_pebibytes,
    "kB" to Res.plurals.spoken_kilobytes,
    "MB" to Res.plurals.spoken_megabytes,
    "GB" to Res.plurals.spoken_gigabytes,
    "TB" to Res.plurals.spoken_terabytes,
    "PB" to Res.plurals.spoken_petabytes,
    "Mbit/s" to Res.plurals.spoken_megabits,
)
