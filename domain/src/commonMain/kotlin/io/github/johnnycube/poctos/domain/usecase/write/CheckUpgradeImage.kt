package io.github.johnnycube.poctos.domain.usecase.write

import dev.zacsweers.metro.Inject

/** What the upgrade sheet warns about the image typed (owner question 3: warned, never refused). */
sealed interface ImageNote {
    /** The image's release is older than the one running. */
    data class Downgrade(val running: String, val image: String) : ImageNote

    /** The image skips at least one minor release; Talos upgrades one minor at a time. */
    data class SkipsMinor(val running: String, val image: String) : ImageNote

    /** The image is the release that runs: the node installs it again. */
    data class SameRelease(val tag: String) : ImageNote

    /** poctos cannot read a release from the image's tag (none, `latest`, a digest only). */
    data object NoVersion : ImageNote

    /**
     * The image is not from Sidero Labs' registry (`ghcr.io/siderolabs/`) or the Image Factory (`factory.talos.dev/`):
     * a mirror, a fork or a typo. The node runs whatever [repository] serves.
     */
    data class OtherRegistry(val repository: String) : ImageNote
}

/**
 * Compares the release in an installer image's tag (`ghcr.io/siderolabs/installer:v1.14.7`, an Image Factory image
 * `factory.talos.dev/installer/<schematic>:v1.14.7`, either with a digest) with the release the node runs. A running
 * release that cannot be read adds no note: the sheet shows that it is unknown.
 */
@Inject
class CheckUpgradeImage {
    operator fun invoke(image: String, runningTag: String?): List<ImageNote> {
        if (image.isBlank()) return emptyList()
        val registry = registryNote(image.trim())
        return listOfNotNull(registry) + releaseNotes(image.trim(), runningTag)
    }

    private fun releaseNotes(image: String, runningTag: String?): List<ImageNote> {
        val target = Release.parse(tagOf(image)) ?: return listOf(ImageNote.NoVersion)
        val running = runningTag?.let(Release::parse) ?: return emptyList()
        return when {
            target < running -> listOf(ImageNote.Downgrade(running.text, target.text))
            target.compareTo(running) == 0 -> listOf(ImageNote.SameRelease(target.text))
            target.major > running.major || target.minor > running.minor + 1 -> listOf(ImageNote.SkipsMinor(running.text, target.text))
            else -> emptyList()
        }
    }

    companion object {
        /** Where Talos installer images come from: Sidero Labs' own registry and the Image Factory. */
        val KNOWN_SOURCES: List<String> = listOf("ghcr.io/siderolabs/", "factory.talos.dev/")

        private fun registryNote(image: String): ImageNote? =
            if (KNOWN_SOURCES.any { image.startsWith(it) }) null else ImageNote.OtherRegistry(repositoryOf(image))

        /** The image without its tag and digest. */
        private fun repositoryOf(image: String): String {
            val name = image.substringBefore('@')
            val colon = name.lastIndexOf(':')
            return if (colon > name.lastIndexOf('/')) name.substring(0, colon) else name
        }

        /** The release in an image's tag (`v1.14.8`), or null: what the progress view expects the node to run after. */
        fun releaseOf(image: String): String? = Release.parse(tagOf(image.trim()))?.text

        /** Whether [running], the tag a node reports, is the release [expected]; a leading `v` does not count. */
        fun sameRelease(running: String, expected: String): Boolean = running.removePrefix("v") == expected.removePrefix("v")

        /** The tag of an image reference: after the last colon that follows the last slash, without a digest. */
        private fun tagOf(image: String): String? {
            val name = image.substringBefore('@')
            val colon = name.lastIndexOf(':')
            return if (colon > name.lastIndexOf('/')) name.substring(colon + 1) else null
        }
    }

    private data class Release(val major: Int, val minor: Int, val patch: Int, val preRelease: String?, val text: String) : Comparable<Release> {
        override fun compareTo(other: Release): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
            .takeIf { it != 0 }
            // A pre-release comes before its release; two pre-releases compare as text.
            ?: when {
                preRelease == other.preRelease -> 0
                preRelease == null -> 1
                other.preRelease == null -> -1
                else -> preRelease.compareTo(other.preRelease)
            }

        companion object {
            private val VERSION = Regex("""^v?(\d{1,4})\.(\d{1,4})\.(\d{1,4})(?:-([0-9A-Za-z.-]{1,64}))?$""")

            fun parse(tag: String?): Release? {
                val match = tag?.let(VERSION::matchEntire) ?: return null
                val (major, minor, patch, pre) = match.destructured
                return Release(major.toInt(), minor.toInt(), patch.toInt(), pre.ifEmpty { null }, tag)
            }
        }
    }
}
