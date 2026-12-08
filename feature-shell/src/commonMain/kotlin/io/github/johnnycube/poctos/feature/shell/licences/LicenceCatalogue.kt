package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Where the licence texts come from: the files of the APK under `assets/licenses/` (P2-19, P2-20). A platform reads them
 * (the Android app opens its assets), so there is no network and no other source. [read] returns null for a name that is
 * not there or cannot be read; the screen then says so instead of crashing.
 */
fun interface LicenceSource {
    suspend fun read(name: String): String?
}

enum class LicenceGroup(val key: String) {
    APP("app"),
    FONTS("fonts"),
    GLYPHS("glyphs"),
    LIBRARIES("libraries"),
    PROTOCOL("protocol"),
    ;

    companion object {
        fun of(key: String): LicenceGroup? = entries.firstOrNull { it.key == key }
    }
}

/** One line of the licence screen. [texts] are the files of `assets/licenses/` that it opens, whole. */
@Immutable
data class LicenceEntry(
    val id: String,
    val group: LicenceGroup,
    val name: String,
    /** The licence in a few words, as shown under the name. */
    val licence: String,
    /** What the entry is in the app. */
    val note: String,
    val texts: List<String>,
)

/** A text of an entry. [text] is null when the file is missing from the APK. */
@Immutable
data class LicenceBody(val file: String, val text: String?)

/** The entries of `index.json`, by group in the order of [LicenceGroup]. */
@Immutable
data class LicenceSection(val group: LicenceGroup, val entries: List<LicenceEntry>)

/**
 * The index of the licence screen and the texts it opens. The index is `licenses/index.json` in the APK; the build holds
 * it against the release runtime classpath (`verifyLicenceIndex`), so a library that ships has an entry.
 */
class LicenceCatalogue(private val source: LicenceSource) {
    /** Null when the index is missing or does not parse; the screen says so. */
    suspend fun entries(): List<LicenceEntry>? = source.read(INDEX)?.let(::parse)

    suspend fun bodies(entry: LicenceEntry): List<LicenceBody> = entry.texts.map { LicenceBody(it, source.read(it)) }

    companion object {
        const val INDEX = "index.json"

        fun sections(entries: List<LicenceEntry>): List<LicenceSection> =
            LicenceGroup.entries.mapNotNull { group ->
                entries.filter { it.group == group }.takeIf { it.isNotEmpty() }?.let { LicenceSection(group, it) }
            }

        /** Null for a text that is not an index of the expected shape. A name that is not a plain file name is dropped. */
        fun parse(json: String): List<LicenceEntry>? = try {
            val entries = Json.parseToJsonElement(json).jsonObject["entries"]?.jsonArray ?: return null
            entries.map { entry(it.jsonObject) ?: return null }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun entry(json: JsonObject): LicenceEntry? {
            val group = LicenceGroup.of(json.string("group") ?: return null) ?: return null
            val texts = (json["texts"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: return null
            if (texts.isEmpty() || !texts.all(::isPlainFileName)) return null
            return LicenceEntry(
                id = json.string("id") ?: return null,
                group = group,
                name = json.string("name") ?: return null,
                licence = json.string("licence") ?: return null,
                note = json.string("note").orEmpty(),
                texts = texts,
            )
        }

        private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }

        /** A file of the folder itself: no path, so an entry cannot reach another folder of the assets. */
        fun isPlainFileName(name: String): Boolean = name.isNotEmpty() && name.all { it.isLetterOrDigit() || it in "._-" } && !name.startsWith(".")
    }
}
