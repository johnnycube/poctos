package io.github.johnnycube.poctos.buildlogic

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

/**
 * The index of the in-app Licences screen: `app-android/licenses/index.json` lists what the screen shows, each entry with
 * the texts that it opens and, for libraries, the modules it covers. The screen is only as honest as the index, so the
 * build holds it against the release runtime classpath and the folders:
 *
 * - every module of the classpath is covered by an entry, so no library ships without its licence shown;
 * - every module pattern still matches a module, so the index does not keep what was dropped;
 * - every library entry has modules, every text named exists, and every text of the folders is named by an entry;
 * - the licence that a library's POM names is one that poctos allows and the one its entry names;
 * - Bouncy Castle, Wire, talos-kmp and the Talos protocol definitions are listed;
 * - the app's notice is the `NOTICE` of the repository, and the notice of talos-kmp is the one its jars carry.
 *
 * A pattern is `group:artifact`, `group:*` or `group.*:*`, which covers the group and every group below it. A pattern is
 * as narrow as the libraries allow: no `com.squareup.*`, and the modules of a library of this project are listed one by one.
 */
object LicenceIndex {
    const val FILE = "index.json"
    val REQUIRED = listOf("bouncycastle", "wire", "talos-protos", "talos-kmp")
    const val APP_ID = "poctos"
    const val APP_NOTICE = "poctos-NOTICE.txt"
    val GROUPS = listOf("app", "fonts", "glyphs", "libraries", "protocol")

    /** A library of this project whose `NOTICE` the index carries, by entry id. */
    val LIBRARY_NOTICES = mapOf("talos-kmp" to "talos-kmp-NOTICE.txt")

    /** The `META-INF/NOTICE` that a released jar of a library of this project carries, or null when it has none. */
    fun jarNotice(jar: File): ByteArray? =
        ZipFile(jar).use { zip -> zip.getEntry("META-INF/NOTICE")?.let { zip.getInputStream(it).readBytes() } }

    /** [name] and [licence] are the words of the screen. */
    data class Entry(
        val id: String,
        val group: String,
        val texts: List<String>,
        val modules: List<String>,
        val name: String = id,
        val licence: String = "",
    )

    fun parse(json: String): List<Entry> {
        val root = JsonSlurper().parseText(json) as Map<*, *>
        return (root["entries"] as List<*>).map { raw ->
            val entry = raw as Map<*, *>
            Entry(
                id = entry["id"] as String,
                group = entry["group"] as String,
                texts = (entry["texts"] as List<*>).map { it as String },
                modules = (entry["modules"] as List<*>?).orEmpty().map { it as String },
                name = entry["name"] as String,
                licence = (entry["licence"] as String?).orEmpty(),
            )
        }
    }

    fun matches(pattern: String, module: String): Boolean {
        val (group, artifact) = module.split(":", limit = 2)
        val (patternGroup, patternArtifact) = pattern.split(":", limit = 2)
        if (patternArtifact != "*" && patternArtifact != artifact) return false
        return if (patternGroup.endsWith(".*")) {
            val base = patternGroup.removeSuffix(".*")
            group == base || group.startsWith("$base.")
        } else {
            group == patternGroup
        }
    }

    /** The [entries] that cover [module], `group:artifact`. */
    fun covering(entries: List<Entry>, module: String): List<Entry> =
        entries.filter { entry -> entry.modules.any { matches(it, module) } }

    /**
     * One line per disagreement; empty when the index, the classpath [modules] (`group:artifact`), the [texts] of the
     * folders and the notices agree. [notices] are the files the notices must equal, by text name; a missing file is a
     * problem of its own.
     *
     * [checkout] names the entry of a library of this project that the build takes from a checkout (`taloskmp.local`)
     * instead of Maven Central. Its modules have other names there and its jars no notice, so for that entry alone two
     * things are not checked: that each of its patterns matches a module, and that its notice equals the jars'. Its
     * modules must still be covered, and every other entry is checked in full.
     */
    fun problems(
        entries: List<Entry>,
        modules: Set<String>,
        texts: Map<String, ByteArray>,
        notices: Map<String, ByteArray?>,
        checkout: String? = null,
    ): List<String> {
        val problems = mutableListOf<String>()
        entries.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { problems += "Entry id $it is used twice." }
        REQUIRED.filter { id -> entries.none { it.id == id } }.forEach { problems += "Entry $it is missing." }
        entries.forEach { entry ->
            if (entry.group !in GROUPS) problems += "Entry ${entry.id} is in the group ${entry.group}, which the screen does not know."
            if (entry.texts.isEmpty()) problems += "Entry ${entry.id} names no text."
            entry.texts.filter { it !in texts }.forEach { problems += "Entry ${entry.id} names $it, which is in no licence folder." }
            if (entry.group == "libraries" && entry.modules.isEmpty()) problems += "Library entry ${entry.id} covers no module."
            entry.modules.filter { pattern -> entry.id != checkout && modules.none { matches(pattern, it) } }
                .forEach { problems += "Entry ${entry.id} covers $it, which no module of the release runtime classpath matches." }
        }
        modules.sorted().filter { module -> entries.none { entry -> entry.modules.any { matches(it, module) } } }
            .forEach { problems += "No entry covers $it, which the release runtime classpath holds." }
        val named = entries.flatMap { it.texts }.toSet()
        (texts.keys - named - FILE).sorted().forEach { problems += "$it is in a licence folder and in no entry." }
        problems += noticeProblems(entries, texts, notices, checkout)
        return problems
    }

    /**
     * One line per library whose POM names a licence that its entry does not, or that poctos does not allow ([Licences]). A
     * library with another project's code in it has two entries, as CameraX's camera-core has that of libyuv.
     * [pomLicences] has the names of the licences in the POM of each module that comes from a repository.
     */
    fun licenceProblems(entries: List<Entry>, pomLicences: Map<String, List<String>>): List<String> =
        pomLicences.toSortedMap().flatMap { (module, names) ->
            val covering = covering(entries, module)
            if (names.isEmpty()) return@flatMap listOf("The POM of $module names no licence.")
            names.mapNotNull { name ->
                val licence = Licences.BY_POM[name]
                when {
                    licence == null -> "$module is under \"$name\", which build-logic's Licences does not allow."
                    covering.isNotEmpty() && covering.none { licence in it.licence } ->
                        "$module is under the $licence, its entry ${covering.joinToString { "${it.id} says ${it.licence}" }}."
                    else -> null
                }
            }
        }

    private fun noticeProblems(
        entries: List<Entry>,
        texts: Map<String, ByteArray>,
        notices: Map<String, ByteArray?>,
        checkout: String?,
    ): List<String> {
        val problems = mutableListOf<String>()
        val wanted = mapOf(APP_ID to APP_NOTICE) + LIBRARY_NOTICES
        wanted.forEach { (id, notice) ->
            val entry = entries.firstOrNull { it.id == id } ?: return@forEach
            if (notice !in entry.texts) problems += "Entry $id does not name its notice $notice."
            if (id == checkout) return@forEach
            val source = notices[notice]
            val packaged = texts[notice]
            when {
                source == null -> problems += "The notice that $notice must equal is missing."
                packaged != null && !packaged.contentEquals(source) -> problems += "$notice differs from its source."
            }
        }
        return problems
    }
}

/** Fails the build when `index.json` and the release runtime classpath or the licence folders disagree ([LicenceIndex]). */
abstract class VerifyLicenceIndex : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: ConfigurableFileCollection

    /** `group:artifact` of every module of the release runtime classpath that is not a module of this build. */
    @get:Input
    abstract val modules: SetProperty<String>

    /** The names of the licences in the POM of each of [modules] that comes from a repository ([Licences.ofPoms]). */
    @get:Input
    abstract val pomLicences: MapProperty<String, List<String>>

    /** [Sbom.nameless]: has to be empty. */
    @get:Input
    abstract val nameless: ListProperty<String>

    /** The `NOTICE` of this repository, which `poctos-NOTICE.txt` must equal. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val appNotice: RegularFileProperty

    /** The jar of the library of this project, from Maven Central. Its `META-INF/NOTICE` is what the copy in the folders must equal. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val libraryJars: ConfigurableFileCollection

    /** True when the library of this project comes from a checkout (`taloskmp.local`): see `checkout` of [LicenceIndex.problems]. */
    @get:Input
    abstract val libraryFromCheckout: Property<Boolean>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        Sbom.refuse(nameless.get())
        val texts = ApkLicences.texts(licences.files.toList())
        val index = texts[LicenceIndex.FILE] ?: throw GradleException("${ApkLicences.LIBRARY_SOURCE}/${LicenceIndex.FILE} is missing.")
        val entries = LicenceIndex.parse(index.decodeToString())
        val notices = mapOf(
            LicenceIndex.APP_NOTICE to appNotice.get().asFile.readBytes(),
            LicenceIndex.LIBRARY_NOTICES.values.single() to libraryJars.files.firstOrNull { it.isFile }?.let { LicenceIndex.jarNotice(it) },
        )
        val checkout = LicenceIndex.LIBRARY_NOTICES.keys.single().takeIf { libraryFromCheckout.get() }
        val problems = LicenceIndex.problems(entries, modules.get(), texts, notices, checkout) +
            LicenceIndex.licenceProblems(entries, pomLicences.get()) +
            entries.filter { Licences.ids(it.licence) == null }
                .map { "The licence of entry ${it.id}, \"${it.licence}\", has a part that Licences has no name of SPDX for." }
        val reportFile: File = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            problems.joinToString(separator = "\n", postfix = "\n").ifBlank {
                "OK: ${entries.size} entries, ${modules.get().size} modules\n"
            },
        )
        if (problems.isNotEmpty()) {
            throw GradleException("The licence index:\n" + problems.joinToString(separator = "\n") { "  - $it" })
        }
    }
}
