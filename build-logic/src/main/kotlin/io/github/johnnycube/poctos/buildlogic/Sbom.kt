package io.github.johnnycube.poctos.buildlogic

import groovy.json.JsonOutput
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.Serializable
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * A library of the release APK as Gradle resolved it: [module] is `group:artifact`, [sha256] the sum of its file (none for
 * a module that is built from source or has no file of its own), [needs] the modules it leads to.
 */
data class ShippedLibrary(val module: String, val version: String, val sha256: String?, val needs: List<String>) : Serializable

/**
 * The list of what the release APK is built from (SBOM), in CycloneDX, for the GitHub release and the vulnerability scan:
 *
 * - every module of the release runtime classpath that is not poctos's own, with version and checksum. R8 removes code that
 *   nothing calls, so little of a library may be left in the APK;
 * - inside the libraries with native code the projects that code is from ([NativeParts]);
 * - what the licence index names beside the libraries: the fonts, their glyph sets and the Talos protocol definitions.
 *
 * The licences are those of the index, which [LicenceIndex] holds against what each library says of itself. Nothing of the
 * machine or the time is in the list, so the same source gives the same one.
 */
object Sbom {
    private const val APP = "io.github.johnnycube.poctos"

    /** The app's own modules, through which [libraries] looks. */
    private fun ResolvedComponentResult.isOwn() = (id as? ProjectComponentIdentifier)?.build?.buildPath == ":"

    private fun ResolvedComponentResult.module() = moduleVersion!!.let { "${it.group}:${it.name}" }

    private fun ResolvedComponentResult.needs(): List<ResolvedComponentResult> = dependencies.filterNot { it.isConstraint }
        .map { (it as? ResolvedDependencyResult ?: throw GradleException("$it is not resolved")).selected }
        .distinct()
        .filter { it != this }

    /**
     * The names of the [files] that are of no library and of no module: a build file named the file itself, as
     * `implementation(files("x.jar"))` does. Such a file has no name, version or licence to list, so no build may ship one.
     */
    fun nameless(files: Collection<ResolvedArtifactResult>): List<String> =
        files.filterNot {
            it.id.componentIdentifier is ModuleComponentIdentifier || it.id.componentIdentifier is ProjectComponentIdentifier
        }
            .map { it.file.name }
            .sorted()

    /** Fails for what [nameless] found. */
    fun refuse(nameless: List<String>) {
        if (nameless.isEmpty()) return
        throw GradleException(
            "The app ships files that a build file names by their path, so nobody can tell what they are: ${nameless.joinToString()}. " +
                "Take the library from a repository.",
        )
    }

    /** The libraries [root] leads to, sorted. */
    fun libraries(root: ResolvedComponentResult, files: Collection<ResolvedArtifactResult>): List<ShippedLibrary> {
        val sums = files.filter { it.id.componentIdentifier is ModuleComponentIdentifier }.associate {
            it.id.componentIdentifier to
                sha256(it.file)
        }
        val found = linkedSetOf<ResolvedComponentResult>()
        val open = ArrayDeque(listOf(root))
        while (open.isNotEmpty()) {
            val component = open.removeFirst()
            if (found.add(component)) open += component.needs()
        }
        return found.filterNot { it.isOwn() }
            .map {
                ShippedLibrary(it.module(), it.moduleVersion!!.version, sums[it.id], it.needs().map { needed -> needed.module() }.sorted())
            }
            .sortedBy { it.module }
    }

    /** The modules that the app's own modules under [root] name themselves. */
    fun direct(root: ResolvedComponentResult): List<String> {
        val own = linkedSetOf<ResolvedComponentResult>()
        val open = ArrayDeque(listOf(root))
        while (open.isNotEmpty()) {
            val component = open.removeFirst()
            if (own.add(component)) open += component.needs().filter { it.isOwn() }
        }
        return own.flatMap { it.needs() }.filterNot { it.isOwn() }.map { it.module() }.distinct().sorted()
    }

    /** The CycloneDX document of poctos [version]. */
    fun document(version: String, libraries: List<ShippedLibrary>, direct: List<String>, index: List<LicenceIndex.Entry>): String {
        val versions = libraries.associate { it.module to it.version }
        fun purl(module: String) = "pkg:maven/${module.replace(':', '/')}@${versions.getValue(module)}"
        fun licences(entry: LicenceIndex.Entry) =
            (Licences.ids(entry.licence) ?: throw GradleException("SPDX has no name for the licence of the entry ${entry.id}."))
                .map { mapOf("license" to mapOf("id" to it)) }
        val app = index.single { it.id == LicenceIndex.APP_ID }
        val appRef = "pkg:github/johnnycube/poctos@v$version"
        val modules = libraries.map { library ->
            val entries = LicenceIndex.covering(index, library.module)
            check(entries.isNotEmpty()) { "No entry of the licence index covers ${library.module}." }
            buildMap {
                put("type", "library")
                put("bom-ref", purl(library.module))
                put("group", library.module.substringBefore(':'))
                put("name", library.module.substringAfter(':'))
                put("version", library.version)
                library.sha256?.let { put("hashes", listOf(mapOf("alg" to "SHA-256", "content" to it))) }
                put("licenses", entries.flatMap(::licences).distinct())
                put("purl", purl(library.module))
                NativeParts.components(library.module, purl(library.module)).takeIf { it.isNotEmpty() }?.let { put("components", it) }
            }
        }
        val others = index.filter { it.id != LicenceIndex.APP_ID && it.modules.isEmpty() }
        val parts = others.map { entry ->
            mapOf(
                "type" to if (entry.group == "protocol") "library" else "file",
                "bom-ref" to "licence-index:${entry.id}",
                "name" to entry.name,
                "licenses" to licences(entry),
            )
        }
        val dependencies = libraries.map { library -> mapOf("ref" to purl(library.module), "dependsOn" to library.needs.map(::purl)) }
        val document = mapOf(
            "bomFormat" to "CycloneDX",
            "specVersion" to "1.6",
            "version" to 1,
            "metadata" to mapOf(
                "component" to mapOf(
                    "type" to "application",
                    "bom-ref" to appRef,
                    "group" to "io.github.johnnycube",
                    "name" to APP.substringAfterLast('.'),
                    "version" to version,
                    "licenses" to licences(app),
                    "purl" to appRef,
                ),
            ),
            "components" to modules + parts,
            "dependencies" to listOf(
                mapOf(
                    "ref" to appRef,
                    "dependsOn" to direct.map(::purl) + parts.map {
                        it["bom-ref"]
                    },
                ),
            ) + dependencies,
        )
        return JsonOutput.prettyPrint(JsonOutput.toJson(document)) + "\n"
    }

    /**
     * What the APK itself says of its libraries: most of AndroidX, Dagger and the coroutines put a file
     * `META-INF/<group>_<artifact>.version` beside their code, and its text is the version. The one of androidx.arch.core:core-runtime
     * 2.2.0 has the name of a Gradle property instead: what is no version says only that the library is there.
     */
    fun versionsIn(apk: File): Map<String, String> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .mapNotNull { entry -> VERSION_FILE.matchEntire(entry.name)?.let { it.groupValues[1] to entry } }
            .associate { (name, entry) -> module(name) to zip.getInputStream(entry).use { it.readBytes() }.decodeToString().trim() }
    }

    private fun module(file: String): String =
        if (file.startsWith(COROUTINES)) "org.jetbrains.kotlinx:" + file.replace('_', '-') else file.replaceFirst('_', ':')

    /** One line per library that the APK names and [libraries] lacks or has in another version. */
    fun problems(inApk: Map<String, String>, libraries: List<ShippedLibrary>): List<String> {
        if (inApk.isEmpty()) return listOf("The APK names no library: the check looks for the wrong files.")
        val versions = libraries.associate { it.module to it.version }
        return inApk.toSortedMap().mapNotNull { (module, version) ->
            val listed = versions[module]
            when {
                listed == null -> "The APK holds $module, which the list lacks."
                version != listed && version.take(1).any { it.isDigit() } -> "The APK holds $module $version, the list $listed."
                else -> null
            }
        }
    }

    private val VERSION_FILE = Regex("""META-INF/([^/]+)\.version""")
    private const val COROUTINES = "kotlinx_coroutines_"

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
}

/** Writes the list of what the release APK is built from ([Sbom]) and compares it with what the APK says of itself. */
@CacheableTask
abstract class WriteSbom : DefaultTask() {
    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val libraries: ListProperty<ShippedLibrary>

    /** The modules that poctos's own modules name themselves. */
    @get:Input
    abstract val direct: ListProperty<String>

    /** [Sbom.nameless]: has to be empty. */
    @get:Input
    abstract val nameless: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: ConfigurableFileCollection

    @get:OutputFile
    abstract val sbom: RegularFileProperty

    @TaskAction
    fun write() {
        Sbom.refuse(nameless.get())
        val index = ApkLicences.texts(licences.files.toList()).getValue(LicenceIndex.FILE).decodeToString()
        val file = sbom.get().asFile
        file.parentFile.mkdirs()
        file.writeText(Sbom.document(versionName.get(), libraries.get(), direct.get(), LicenceIndex.parse(index)))
    }
}

/**
 * Fails unless every library that the release APK names is in the list of [WriteSbom], in the same version, and the code in its
 * native libraries is what [NativeParts] says.
 */
@CacheableTask
abstract class VerifySbom : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:Input
    abstract val libraries: ListProperty<ShippedLibrary>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val apks = apkDirectory.get().asFile.listFiles { file -> file.extension == "apk" }.orEmpty()
        if (apks.isEmpty()) throw GradleException("No APK in ${apkDirectory.get().asFile}.")
        val named = apks.map { Sbom.versionsIn(it) }
        val problems = named.flatMap { Sbom.problems(it, libraries.get()) } +
            apks.flatMap { NativeParts.problems(NativeParts.librariesIn(it)) }
        val file = report.get().asFile
        file.parentFile.mkdirs()
        file.writeText(
            problems.joinToString("\n", postfix = "\n").ifBlank {
                "OK: ${named.first().size} of ${libraries.get().size} libraries name themselves in the APK\n"
            },
        )
        if (problems.isNotEmpty()) throw GradleException("The list of what the APK holds:\n" + problems.joinToString("\n") { "  - $it" })
    }
}
