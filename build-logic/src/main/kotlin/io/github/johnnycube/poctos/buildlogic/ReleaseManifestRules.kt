package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Release hygiene rules that only the merged manifest can answer (security review, finding 24): libraries add
 * components and attributes the app's own manifest never shows, so the source manifest is not enough.
 */
object ReleaseManifestRules {
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private val componentTags = listOf("activity", "activity-alias", "service", "receiver", "provider")

    /**
     * Returns one line per broken rule:
     * - the application is not debuggable;
     * - every exported component is on [allowedExported], or guarded by a permission in [allowedGuardPermissions]
     *   that only the system holds (for example `android.permission.DUMP` on the profile installer receiver);
     * - every exported activity sets `android:taskAffinity=""`, so another app cannot place it in its task.
     */
    fun violations(manifestXml: String, allowedExported: Set<String>, allowedGuardPermissions: Set<String>): List<String> {
        val document = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(manifestXml.byteInputStream())
        val manifest = document.documentElement
        val packageName = manifest.getAttribute("package")
        val result = mutableListOf<String>()

        val application = manifest.getElementsByTagName("application").item(0) as Element?
        if (application?.getAttributeNS(ANDROID_NS, "debuggable") == "true") {
            result += "The release manifest is debuggable."
        }

        for (tag in componentTags) {
            val nodes = manifest.getElementsByTagName(tag)
            for (index in 0 until nodes.length) {
                val component = nodes.item(index) as Element
                if (component.getAttributeNS(ANDROID_NS, "exported") != "true") continue
                val name = component.getAttributeNS(ANDROID_NS, "name").let { if (it.startsWith(".")) packageName + it else it }
                val permission = component.getAttributeNS(ANDROID_NS, "permission")
                if (name !in allowedExported && permission !in allowedGuardPermissions) {
                    result += "$tag $name is exported but not on the allow-list."
                }
                if (tag == "activity" && component.getAttributeNodeNS(ANDROID_NS, "taskAffinity")?.value != "") {
                    result += "Exported activity $name must set android:taskAffinity=\"\"."
                }
            }
        }
        return result
    }
}

/** Runs [ReleaseManifestRules] on the merged manifest of a release variant and fails the build on a violation. */
@CacheableTask
abstract class VerifyReleaseManifest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** Fully qualified class names of the components that may be exported. */
    @get:Input
    abstract val allowedExported: SetProperty<String>

    @get:Input
    abstract val allowedGuardPermissions: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val violations = ReleaseManifestRules.violations(
            mergedManifest.get().asFile.readText(),
            allowedExported.get(),
            allowedGuardPermissions.get(),
        )
        val reportFile: File = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(violations.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK\n" })
        if (violations.isNotEmpty()) {
            throw GradleException("Release manifest check failed:\n" + violations.joinToString(separator = "\n") { "  - $it" })
        }
    }
}
