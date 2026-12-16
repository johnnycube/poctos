package io.github.johnnycube.poctos.buildlogic

import java.io.Serializable

/**
 * The layer a module belongs to. The dependency rule of the app (CONTRIBUTING.md, "Architecture rules") is stated per
 * layer, so every module must map to exactly one kind before its dependencies can be judged.
 */
enum class ModuleKind {
    DOMAIN,
    DOMAIN_TESTING,
    NAVIGATION,
    UI_KIT,

    /** Screenshot and Compose test helpers shared by the UI modules. Test configurations only, like [DOMAIN_TESTING]. */
    UI_TESTING,
    DATA,

    /** The Talos gateway: the only module besides [DATA_TALOS_WRITES] that knows talos-kmp, and it reads only. */
    DATA_TALOS,

    /**
     * The write channel of the gateway (M4-5): the only module that may declare talos-kmp's writes artifact and opt in to
     * its writes. It depends on `domain` alone among the app's modules, and only [DATA_TALOS] and the app use it. It is
     * created by a later step; until then the rules hold with no such module.
     */
    DATA_TALOS_WRITES,
    FEATURE,
    APP,
    ;

    companion object {
        private val exact = mapOf(
            "domain" to DOMAIN,
            "domain-testing" to DOMAIN_TESTING,
            "navigation" to NAVIGATION,
            "ui-kit" to UI_KIT,
            "ui-testing" to UI_TESTING,
            "data-talos" to DATA_TALOS,
            "data-talos-writes" to DATA_TALOS_WRITES,
        )

        private val prefixes = listOf(
            "data-" to DATA,
            "feature-" to FEATURE,
            "app-" to APP,
        )

        /**
         * Classifies by name so a new module is covered the moment it is included: `data-vault` is an adapter,
         * `feature-machines` a feature, `app-ios` a shell. A name that fits nothing returns null and fails the check,
         * because guessing a layer would let a new module escape the rule.
         */
        fun of(moduleName: String): ModuleKind? =
            exact[moduleName] ?: prefixes.firstOrNull { (prefix, _) -> moduleName.startsWith(prefix) }?.second

        /**
         * The modules that hold the client library and the credentials: the gateway and its write channel. They build for
         * the JVM alone, which Android consumes, because the write fence is the compile classpath and Kotlin/Native does
         * not keep a library's implementation dependencies off it (M4-5 design, E3).
         */
        val GATEWAYS: Set<ModuleKind> = setOf(DATA_TALOS, DATA_TALOS_WRITES)
    }
}

/** One dependency as written in a build file, before any resolution or substitution. */
data class DeclaredDependency(
    val configuration: String,
    val target: String,
    val isProject: Boolean,
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L

        fun project(configuration: String, path: String) = DeclaredDependency(configuration, path, isProject = true)

        fun external(configuration: String, group: String?, name: String) =
            DeclaredDependency(configuration, "${group.orEmpty()}:$name", isProject = false)
    }
}

/**
 * The module dependency rule as data. Kept free of Gradle types so it is unit tested without a build, and so the
 * rule reads as one table when a module is added.
 */
object ModuleDependencyRules {
    /** Module kinds each kind may use in production code. [ModuleKind.APP] is the composition root. */
    private val allowedProjectKinds: Map<ModuleKind, Set<ModuleKind>> = mapOf(
        ModuleKind.DOMAIN to emptySet(),
        ModuleKind.DOMAIN_TESTING to setOf(ModuleKind.DOMAIN),
        ModuleKind.NAVIGATION to setOf(ModuleKind.DOMAIN),
        ModuleKind.UI_KIT to setOf(ModuleKind.DOMAIN, ModuleKind.NAVIGATION),
        ModuleKind.UI_TESTING to setOf(ModuleKind.DOMAIN, ModuleKind.NAVIGATION, ModuleKind.UI_KIT),
        ModuleKind.DATA to setOf(ModuleKind.DOMAIN),
        // The gateway hands the write channel the clients it builds; the one named exception to "adapters never depend
        // on each other".
        ModuleKind.DATA_TALOS to setOf(ModuleKind.DOMAIN, ModuleKind.DATA_TALOS_WRITES),
        ModuleKind.DATA_TALOS_WRITES to setOf(ModuleKind.DOMAIN),
        ModuleKind.FEATURE to setOf(ModuleKind.DOMAIN, ModuleKind.UI_KIT, ModuleKind.NAVIGATION),
        // Everything except another shell and the test helpers: test doubles must never ship in the app.
        ModuleKind.APP to ModuleKind.entries.toSet() - ModuleKind.APP - ModuleKind.DOMAIN_TESTING - ModuleKind.UI_TESTING,
    )

    /** Modules every test source set may use on top of its production dependencies. */
    private val testOnlyKinds = setOf(ModuleKind.DOMAIN_TESTING, ModuleKind.UI_TESTING)

    /**
     * Modules a kind may use in its tests beside [testOnlyKinds]. The gateway's live test that really reboots a machine keeps
     * its action log in the app's own database, since a hold on a machine after a restart rests on it.
     */
    private val testOnlyModules = mapOf(ModuleKind.DATA_TALOS to setOf("data-db"))

    /**
     * External libraries `domain` may use in production code. The domain stays pure Kotlin: coroutines and the
     * Metro annotations, nothing with JSON, IO or a platform.
     */
    private val domainExternalAllowList = listOf(
        "org.jetbrains.kotlin:kotlin-stdlib",
        "org.jetbrains.kotlinx:kotlinx-coroutines-core",
        "dev.zacsweers.metro:runtime",
    )

    /** Only the Talos gateway adapter knows the client library (CONTRIBUTING.md, "Architecture rules"). */
    private const val TALOS_KMP_PREFIX = "talos-kmp"

    /**
     * The library's writes artifact (M4-5). Only the write channel declares it, in any configuration, tests included:
     * a module without it on its compile classpath cannot call a write. `checkCompileClasspaths` judges what resolves.
     */
    const val WRITES_ARTIFACT = "talos-kmp-writes"

    /**
     * The library's artifacts for tests: its fake client, whose writes succeed without a machine, and its protocol types,
     * which it promises nothing for and which the tests' fake server answers with. Production code has no use for either.
     */
    private val testArtifacts = listOf("talos-kmp-testing", "talos-kmp-protocol")

    /** The modules that may declare [TALOS_KMP_PREFIX] artifacts, and the one that may declare [WRITES_ARTIFACT]. */
    private val libraryKinds = setOf(ModuleKind.DATA_TALOS, ModuleKind.DATA_TALOS_WRITES)
    private val writesKind = ModuleKind.DATA_TALOS_WRITES

    private val bucketSuffixes = listOf("Api", "Implementation", "CompileOnly", "CompileOnlyApi", "RuntimeOnly")
    private val bucketNames = setOf("api", "implementation", "compileOnly", "compileOnlyApi", "runtimeOnly")

    /**
     * True for configurations a build file declares dependencies in (`commonMainApi`, `implementation`,
     * `debugRuntimeOnly`). Resolvable and tool configurations such as compiler plugin classpaths are skipped:
     * the Kotlin and Android plugins fill them with their own artifacts, which says nothing about layering.
     */
    fun isDeclarationBucket(configuration: String): Boolean =
        configuration in bucketNames || bucketSuffixes.any { configuration.endsWith(it) && configuration.length > it.length }

    /** Test source sets may use the shared fakes in `domain-testing`; production source sets may not. */
    fun isTestConfiguration(configuration: String): Boolean = configuration.contains("test", ignoreCase = true)

    /**
     * `debugImplementation` and friends of the app. The debug app serves its demo clusters from the fakes of
     * `domain-testing`; the release variant never sees them, because its classpath is
     * built from `releaseImplementation` and the shared buckets only. Only the composition root gets this exception: a
     * library's debug build is the code it publishes.
     */
    fun isDebugConfiguration(configuration: String): Boolean = configuration.startsWith("debug")

    /**
     * Returns one human-readable line per broken rule; an empty list means the module is fine. Lines name the
     * module, the configuration and the target, so a failing build tells the author exactly which line to change.
     */
    fun violations(modulePath: String, dependencies: List<DeclaredDependency>): List<String> {
        val moduleName = modulePath.substringAfterLast(':')
        val kind = ModuleKind.of(moduleName)
            ?: return listOf(
                "$modulePath: no layer for module name '$moduleName'. Use domain, domain-testing, navigation, " +
                    "ui-kit, ui-testing, data-*, feature-* or app-*, or add the module to ModuleKind in build-logic.",
            )
        return dependencies
            .filter { isDeclarationBucket(it.configuration) }
            .mapNotNull { dependency ->
                if (dependency.isProject) {
                    projectViolation(modulePath, kind, dependency)
                } else {
                    externalViolation(modulePath, kind, dependency)
                }
            }
            .distinct()
    }

    private fun projectViolation(modulePath: String, kind: ModuleKind, dependency: DeclaredDependency): String? {
        val targetName = dependency.target.substringAfterLast(':')
        val targetKind = ModuleKind.of(targetName)
            ?: return "$modulePath: ${dependency.configuration} uses ${dependency.target}, which has no layer."
        val allowed = allowedProjectKinds.getValue(kind).toMutableSet()
        if (isTestConfiguration(dependency.configuration)) {
            if (targetName in testOnlyModules[kind].orEmpty()) return null
            allowed += testOnlyKinds - kind
        }
        if (kind == ModuleKind.APP && isDebugConfiguration(dependency.configuration)) {
            allowed += ModuleKind.DOMAIN_TESTING
        }
        return if (targetKind in allowed) {
            null
        } else {
            "$modulePath (${kind.label}) must not depend on ${dependency.target} (${targetKind.label}) " +
                "in ${dependency.configuration}. Allowed: ${allowed.sorted().joinToString { it.label }.ifEmpty { "no module" }}."
        }
    }

    private fun externalViolation(modulePath: String, kind: ModuleKind, dependency: DeclaredDependency): String? {
        val (group, name) = dependency.target.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        if (isWritesArtifact(name) && kind != writesKind) {
            return "$modulePath must not depend on ${dependency.target} in ${dependency.configuration}. " +
                "Only data-talos-writes may use talos-kmp's writes."
        }
        if (name.startsWith(TALOS_KMP_PREFIX) && kind !in libraryKinds) {
            return "$modulePath must not depend on ${dependency.target} in ${dependency.configuration}. " +
                "Only data-talos and data-talos-writes may use talos-kmp."
        }
        if (testArtifacts.any { isArtifact(name, it) } && !isTestConfiguration(dependency.configuration)) {
            return "$modulePath must not depend on ${dependency.target} in ${dependency.configuration}. " +
                "Only tests may use it."
        }
        if (kind == ModuleKind.DOMAIN && !isTestConfiguration(dependency.configuration)) {
            val coordinate = "$group:$name"
            if (domainExternalAllowList.none { coordinate.startsWith(it) }) {
                return "$modulePath must stay pure Kotlin but uses ${dependency.target} in ${dependency.configuration}. " +
                    "Allowed: ${domainExternalAllowList.joinToString()}."
            }
        }
        return null
    }

    /** The writes artifact by name, or one of its platform artifacts (`talos-kmp-writes-jvm`). */
    fun isWritesArtifact(name: String): Boolean = isArtifact(name, WRITES_ARTIFACT)

    private fun isArtifact(name: String, artifact: String): Boolean = name == artifact || name.startsWith("$artifact-")

    private val ModuleKind.label: String get() = name.lowercase().replace('_', '-')
}
