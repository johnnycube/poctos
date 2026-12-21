package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.w3c.dom.Element
import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The licences poctos may ship: those the licence index names, by its own words for them. A library under another one fails
 * the build ([LicenceIndex.licenceProblems]). Add one only when it is compatible with the Apache License 2.0 of poctos, and
 * when whoever passes the app on has to do no more for it than keep a notice.
 */
object Licences {
    private const val APACHE = "Apache License 2.0"
    private const val MIT = "MIT License"
    private const val BSD = "BSD 3-Clause License"

    /** SPDX's name for each licence of the index. */
    private val SPDX = mapOf(
        APACHE to "Apache-2.0",
        MIT to "MIT",
        BSD to "BSD-3-Clause",
        "Mozilla Public License 2.0" to "MPL-2.0",
        "SIL Open Font License 1.1" to "OFL-1.1",
        "SIL OFL 1.1" to "OFL-1.1",
        "MIT" to "MIT",
        "CC BY 4.0" to "CC-BY-4.0",
        "The Unlicense" to "Unlicense",
    )

    /** The index's words for a licence, by the name that the POM of a library gives it. */
    val BY_POM = mapOf(
        "Apache-2.0" to APACHE,
        "Apache 2.0" to APACHE,
        "Apache License, Version 2.0" to APACHE,
        "The Apache License, Version 2.0" to APACHE,
        "The Apache Software License, Version 2.0" to APACHE,
        "BSD-3-Clause" to BSD,
        "https://www.zetetic.net/sqlcipher/license/" to BSD,
        "Bouncy Castle Licence" to MIT,
        "The MIT License" to MIT,
        // talos-kmp-protocol: its types are generated from the Talos protocol definitions, which are under the MPL. Their
        // source is public, in talos-kmp's repository; the licences screen has the text.
        "MPL-2.0" to "Mozilla Public License 2.0",
    )

    /**
     * SPDX's names for what the index says of an entry, or null when one has none. An entry with several says them as
     * "A and B", "A (icons), B (font)" or "A; the part: B".
     */
    fun ids(licence: String): List<String>? {
        val names = licence.split("; ", ", ", " and ").map { it.substringAfterLast(": ").substringBefore(" (") }
        return names.map { SPDX[it] ?: return null }.distinct()
    }

    /** The names of the licences in the POM of each of [modules], or of its nearest parent that names any. */
    fun ofPoms(project: Project, modules: Collection<ModuleComponentIdentifier>): Map<String, List<String>> =
        modules.associate { "${it.group}:${it.module}" to ofPom(project, it.group, it.module, it.version) }.toSortedMap()

    private fun ofPom(project: Project, group: String, module: String, version: String): List<String> {
        val query = project.dependencies.createArtifactResolutionQuery().forModule(group, module, version)
            .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
        val pom = query.execute().resolvedComponents.flatMap { it.getArtifacts(MavenPomArtifact::class.java) }
            .filterIsInstance<ResolvedArtifactResult>().firstOrNull()?.file ?: return emptyList()
        val (licences, parent) = read(pom)
        if (licences.isNotEmpty() || parent == null) return licences
        return ofPom(project, parent.first, parent.second, parent.third)
    }

    /** The licences that a POM names itself, and its parent. */
    fun read(pom: File): Pair<List<String>, Triple<String, String, String>?> {
        val root = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(pom).documentElement
        fun Element.children(name: String): List<Element> =
            (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == name }
        fun Element.text(name: String) = children(name).first().textContent.trim()

        // A licence without a name is under its address.
        fun Element.name() = (children("name") + children("url")).firstOrNull()?.textContent?.trim().orEmpty()
        val licences = root.children("licenses").flatMap { it.children("license") }.map { it.name() }
        val parent = root.children("parent").firstOrNull()?.let { Triple(it.text("groupId"), it.text("artifactId"), it.text("version")) }
        return licences to parent
    }
}
