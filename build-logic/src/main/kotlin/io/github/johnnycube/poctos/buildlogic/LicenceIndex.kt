package io.github.johnnycube.poctos.buildlogic

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * The index of the in-app licence screen (P2-20): `app-android/licenses/index.json` lists what the screen shows, each
 * entry with the texts that it opens and, for libraries, the modules it covers. The screen is only as honest as the
 * index, so the build holds it against the release runtime classpath and the folders:
 *
 * - every module of the classpath is covered by an entry, so no library ships without its licence shown;
 * - every module pattern still matches a module, so the index does not keep what was dropped;
 * - every text named exists, and every text of the folders is named by an entry;
 * - Bouncy Castle, Wire and the Talos protocol definitions are listed.
 *
 * A pattern is `group:artifact`, `group:*`, or `group.*:*`, which covers the group and every group below it.
 */
object LicenceIndex {
    const val FILE = "index.json"
    val REQUIRED = listOf("bouncycastle", "wire", "talos-protos")

    data class Entry(val id: String, val group: String, val texts: List<String>, val modules: List<String>)

    fun parse(json: String): List<Entry> {
        val root = JsonSlurper().parseText(json) as Map<*, *>
        return (root["entries"] as List<*>).map { raw ->
            val entry = raw as Map<*, *>
            Entry(
                id = entry["id"] as String,
                group = entry["group"] as String,
                texts = (entry["texts"] as List<*>).map { it as String },
                modules = (entry["modules"] as List<*>?).orEmpty().map { it as String },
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

    /** One line per disagreement; empty when the index, the classpath [modules] (`group:artifact`) and [textNames] agree. */
    fun problems(entries: List<Entry>, modules: Set<String>, textNames: Set<String>): List<String> {
        val problems = mutableListOf<String>()
        entries.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { problems += "Entry id $it is used twice." }
        REQUIRED.filter { id -> entries.none { it.id == id } }.forEach { problems += "Entry $it is missing." }
        entries.forEach { entry ->
            if (entry.texts.isEmpty()) problems += "Entry ${entry.id} names no text."
            entry.texts.filter { it !in textNames }.forEach { problems += "Entry ${entry.id} names $it, which is in no licence folder." }
            entry.modules.filter { pattern -> modules.none { matches(pattern, it) } }
                .forEach { problems += "Entry ${entry.id} covers $it, which no module of the release runtime classpath matches." }
        }
        modules.sorted().filter { module -> entries.none { entry -> entry.modules.any { matches(it, module) } } }
            .forEach { problems += "No entry covers $it, which the release runtime classpath holds." }
        val named = entries.flatMap { it.texts }.toSet()
        (textNames - named - FILE).sorted().forEach { problems += "$it is in a licence folder and in no entry." }
        return problems
    }
}

/** Fails the build when `index.json` and the release runtime classpath or the licence folders disagree ([LicenceIndex]). */
abstract class VerifyLicenceIndex : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: ConfigurableFileCollection

    /** `group:artifact` of every module of the release runtime classpath. */
    @get:Input
    abstract val modules: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val texts = ApkLicences.texts(licences.files.toList())
        val index = texts[LicenceIndex.FILE] ?: throw GradleException("${ApkLicences.LIBRARY_SOURCE}/${LicenceIndex.FILE} is missing.")
        val entries = LicenceIndex.parse(index.decodeToString())
        val problems = LicenceIndex.problems(entries, modules.get(), texts.keys)
        val reportFile: File = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(problems.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK: ${entries.size} entries, ${modules.get().size} modules\n" })
        if (problems.isNotEmpty()) {
            throw GradleException("The licence index:\n" + problems.joinToString(separator = "\n") { "  - $it" })
        }
    }
}
