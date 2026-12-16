package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.ModuleDependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.language.base.plugins.LifecycleBasePlugin

/**
 * Applied once, in the root build file. It adds `checkModuleDependencies` to every subproject and hooks it into
 * `check`, so a module added by `include(...)` is covered without touching its build file. Applying it per module
 * would let a new module skip the rule by forgetting one line.
 */
class ModuleDependenciesPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        require(target == target.rootProject) { "Apply poctos.module-dependencies in the root build file only." }
        target.subprojects { registerCheck(this) }
    }

    private fun registerCheck(project: Project) {
        val checkTask = project.tasks.register(TASK_NAME, CheckModuleDependencies::class.java) {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Fails if this module breaks the module dependency rule of the app."
            modulePath.set(project.path)
            // Read lazily: build files add dependencies after this plugin ran.
            declaredDependencies.set(project.provider { declaredDependenciesOf(project) })
            report.set(project.layout.buildDirectory.file("reports/module-dependencies.txt"))
        }
        project.tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(checkTask) }
    }

    private fun declaredDependenciesOf(project: Project): List<DeclaredDependency> =
        project.configurations
            .filter { ModuleDependencyRules.isDeclarationBucket(it.name) }
            .flatMap { configuration ->
                configuration.dependencies.mapNotNull { dependency ->
                    when (dependency) {
                        is ProjectDependency -> DeclaredDependency.project(configuration.name, dependency.path)
                        is ModuleDependency -> DeclaredDependency.external(configuration.name, dependency.group, dependency.name)
                        else -> null
                    }
                }
            }

    companion object {
        const val TASK_NAME = "checkModuleDependencies"
    }
}

/** Judges the declared dependencies of one module. The rule itself lives in [ModuleDependencyRules]. */
@CacheableTask
abstract class CheckModuleDependencies : DefaultTask() {
    @get:Input
    abstract val modulePath: Property<String>

    @get:Input
    abstract val declaredDependencies: ListProperty<DeclaredDependency>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val violations = ModuleDependencyRules.violations(modulePath.get(), declaredDependencies.get())
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(violations.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK\n" })
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Module dependency rule broken (see CONTRIBUTING.md, \"Modules\"):\n" +
                    violations.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }
}
