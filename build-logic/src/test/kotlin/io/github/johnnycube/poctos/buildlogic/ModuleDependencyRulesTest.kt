package io.github.johnnycube.poctos.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModuleDependencyRulesTest {
    private fun project(configuration: String, path: String) = DeclaredDependency.project(configuration, path)

    private fun external(configuration: String, coordinate: String) =
        DeclaredDependency.external(configuration, coordinate.substringBefore(':'), coordinate.substringAfter(':'))

    @Test
    fun `classifies modules by exact name first, then by prefix`() {
        assertEquals(ModuleKind.DOMAIN, ModuleKind.of("domain"))
        assertEquals(ModuleKind.DOMAIN_TESTING, ModuleKind.of("domain-testing"))
        assertEquals(ModuleKind.DATA_TALOS, ModuleKind.of("data-talos"))
        assertEquals(ModuleKind.DATA, ModuleKind.of("data-vault"))
        assertEquals(ModuleKind.FEATURE, ModuleKind.of("feature-machines"))
        assertEquals(ModuleKind.APP, ModuleKind.of("app-ios"))
        assertEquals(null, ModuleKind.of("utils"))
    }

    @Test
    fun `the current module graph passes`() {
        assertEquals(emptyList(), ModuleDependencyRules.violations(":navigation", listOf(project("commonMainApi", ":domain"))))
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-db", listOf(project("commonMainImplementation", ":domain"))))
        assertEquals(emptyList(), ModuleDependencyRules.violations(":ui-kit", listOf(project("commonMainApi", ":domain"))))
        val app = listOf(":domain", ":ui-kit", ":data-talos").map { project("implementation", it) }
        assertEquals(emptyList(), ModuleDependencyRules.violations(":app-android", app))
    }

    @Test
    fun `a feature must not use an adapter or another feature`() {
        val violations = ModuleDependencyRules.violations(
            ":feature-resources",
            listOf(project("commonMainImplementation", ":data-talos"), project("commonMainImplementation", ":feature-clusters")),
        )
        assertEquals(2, violations.size)
        assertTrue(violations[0].contains(":data-talos"), violations[0])
        assertTrue(violations[1].contains(":feature-clusters"), violations[1])
    }

    @Test
    fun `features may use domain, ui-kit and navigation`() {
        val dependencies = listOf(":domain", ":ui-kit", ":navigation").map { project("commonMainImplementation", it) }
        assertEquals(emptyList(), ModuleDependencyRules.violations(":feature-shell", dependencies))
    }

    @Test
    fun `only data-talos may use talos-kmp, the app shell included`() {
        val client = external("commonMainImplementation", "io.github.johnnycube:talos-kmp-client")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-talos", listOf(client)))
        assertEquals(1, ModuleDependencyRules.violations(":app-android", listOf(client.copy(configuration = "implementation"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":data-db", listOf(client)).size)
        val inTests = client.copy(configuration = "commonTestImplementation")
        assertEquals(1, ModuleDependencyRules.violations(":feature-clusters", listOf(inTests)).size)
    }

    @Test
    fun `domain stays pure Kotlin in production code`() {
        val allowed = listOf(
            external("commonMainApi", "org.jetbrains.kotlinx:kotlinx-coroutines-core"),
            external("commonMainImplementation", "dev.zacsweers.metro:runtime"),
            external("commonMainImplementation", "org.jetbrains.kotlin:kotlin-stdlib"),
            external("commonTestImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-test"),
        )
        assertEquals(emptyList(), ModuleDependencyRules.violations(":domain", allowed))
        val json = external("commonMainImplementation", "org.jetbrains.kotlinx:kotlinx-serialization-json")
        assertEquals(1, ModuleDependencyRules.violations(":domain", listOf(json)).size)
        assertEquals(1, ModuleDependencyRules.violations(":domain", listOf(project("commonMainImplementation", ":ui-kit"))).size)
    }

    /** It ships and says of itself that it reaches no network, so nothing on its classpath could. */
    @Test
    fun `the demo is as pure as the domain and only the app uses it`() {
        assertEquals(ModuleKind.DATA_DEMO, ModuleKind.of("data-demo"))
        val domain = project("commonMainImplementation", ":domain")
        val coroutines = external("commonMainImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-core")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-demo", listOf(domain, coroutines)))
        listOf("com.squareup.okhttp3:okhttp", "io.ktor:ktor-client-core", "io.github.johnnycube:talos-kmp-client").forEach {
            assertTrue(ModuleDependencyRules.violations(":data-demo", listOf(external("commonMainImplementation", it))).isNotEmpty(), it)
        }
        listOf(":data-talos", ":data-talos-writes", ":data-db", ":data-vault", ":ui-kit", ":domain-testing").forEach {
            assertEquals(1, ModuleDependencyRules.violations(":data-demo", listOf(project("commonMainImplementation", it))).size, it)
        }
        val inTests = listOf(":domain-testing", ":data-db").map { project("jvmTestImplementation", it) }
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-demo", inTests))
        val demo = project("commonMainImplementation", ":data-demo")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":app-android", listOf(demo.copy(configuration = "implementation"))))
        listOf(":feature-shell", ":data-talos", ":ui-kit", ":domain").forEach {
            assertEquals(1, ModuleDependencyRules.violations(it, listOf(demo)).size, it)
        }
    }

    @Test
    fun `fakes from domain-testing are for tests only`() {
        val fakesInTests = listOf(project("commonTestImplementation", ":domain-testing"))
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-db", fakesInTests))
        assertEquals(emptyList(), ModuleDependencyRules.violations(":domain", fakesInTests))
        assertEquals(1, ModuleDependencyRules.violations(":data-db", listOf(project("commonMainImplementation", ":domain-testing"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":app-android", listOf(project("implementation", ":domain-testing"))).size)
    }

    @Test
    fun `the gateway's tests may use the database, its production code and other modules may not`() {
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-talos", listOf(project("jvmTestImplementation", ":data-db"))))
        assertEquals(1, ModuleDependencyRules.violations(":data-talos", listOf(project("jvmMainImplementation", ":data-db"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":data-talos", listOf(project("jvmTestImplementation", ":data-vault"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":data-talos-writes", listOf(project("jvmTestImplementation", ":data-db"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":feature-machines", listOf(project("commonTestImplementation", ":data-db"))).size)
    }

    @Test
    fun `ui-testing is a test-only module like domain-testing`() {
        assertEquals(ModuleKind.UI_TESTING, ModuleKind.of("ui-testing"))
        val production = listOf(":domain", ":navigation", ":ui-kit").map { project("desktopMainApi", it) }
        assertEquals(emptyList(), ModuleDependencyRules.violations(":ui-testing", production))
        assertEquals(1, ModuleDependencyRules.violations(":ui-testing", listOf(project("desktopMainApi", ":feature-shell"))).size)
        assertEquals(
            emptyList(),
            ModuleDependencyRules.violations(":feature-shell", listOf(project("desktopTestImplementation", ":ui-testing"))),
        )
        assertEquals(emptyList(), ModuleDependencyRules.violations(":ui-kit", listOf(project("desktopTestImplementation", ":ui-testing"))))
        assertEquals(1, ModuleDependencyRules.violations(":feature-shell", listOf(project("commonMainImplementation", ":ui-testing"))).size)
        assertEquals(1, ModuleDependencyRules.violations(":app-android", listOf(project("implementation", ":ui-testing"))).size)
    }

    @Test
    fun `no build of the app holds a fake, the debug build neither`() {
        for (configuration in listOf("debugImplementation", "releaseImplementation", "minifiedImplementation", "implementation")) {
            val fakes = listOf(project(configuration, ":domain-testing"))
            assertEquals(1, ModuleDependencyRules.violations(":app-android", fakes).size, configuration)
        }
        val inTests = listOf("testImplementation", "testDebugImplementation").map { project(it, ":domain-testing") }
        assertEquals(emptyList(), ModuleDependencyRules.violations(":app-android", inTests))
    }

    @Test
    fun `ui-kit may use navigation but navigation may not use ui-kit`() {
        assertEquals(emptyList(), ModuleDependencyRules.violations(":ui-kit", listOf(project("commonMainApi", ":navigation"))))
        assertEquals(1, ModuleDependencyRules.violations(":navigation", listOf(project("commonMainApi", ":ui-kit"))).size)
    }

    @Test
    fun `an unclassified module fails with a hint`() {
        val violations = ModuleDependencyRules.violations(":utils", emptyList())
        assertEquals(1, violations.size)
        assertTrue(violations.single().contains("ModuleKind"))
    }

    @Test
    fun `tool configurations of the Kotlin and Android plugins are ignored`() {
        assertTrue(ModuleDependencyRules.isDeclarationBucket("commonMainApi"))
        assertTrue(ModuleDependencyRules.isDeclarationBucket("implementation"))
        assertTrue(ModuleDependencyRules.isDeclarationBucket("debugRuntimeOnly"))
        assertTrue(!ModuleDependencyRules.isDeclarationBucket("kotlinCompilerPluginClasspathMain"))
        assertTrue(!ModuleDependencyRules.isDeclarationBucket("commonMainImplementationDependenciesMetadata"))
        val pluginClasspath = DeclaredDependency.project("kotlinCompilerPluginClasspathMain", ":feature-x")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":domain", listOf(pluginClasspath)))
    }

    @Test
    fun `the write channel is a kind of its own, and only the gateway and the app use it`() {
        assertEquals(ModuleKind.DATA_TALOS_WRITES, ModuleKind.of("data-talos-writes"))
        assertEquals(setOf(ModuleKind.DATA_TALOS, ModuleKind.DATA_TALOS_WRITES), ModuleKind.GATEWAYS)
        val channel = project("commonMainImplementation", ":data-talos-writes")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-talos", listOf(channel)))
        assertEquals(emptyList(), ModuleDependencyRules.violations(":app-android", listOf(channel.copy(configuration = "implementation"))))
        listOf(":feature-machines", ":data-db", ":ui-kit", ":domain").forEach {
            assertEquals(1, ModuleDependencyRules.violations(it, listOf(channel)).size, it)
        }
    }

    @Test
    fun `the write channel depends on the domain alone among the app's modules`() {
        assertEquals(
            emptyList(),
            ModuleDependencyRules.violations(":data-talos-writes", listOf(project("commonMainImplementation", ":domain"))),
        )
        assertEquals(
            emptyList(),
            ModuleDependencyRules.violations(":data-talos-writes", listOf(project("jvmTestImplementation", ":domain-testing"))),
        )
        listOf(":data-talos", ":data-db", ":ui-kit", ":navigation", ":feature-machines").forEach {
            assertEquals(
                1,
                ModuleDependencyRules.violations(":data-talos-writes", listOf(project("commonMainImplementation", it))).size,
                it,
            )
        }
    }

    @Test
    fun `only the write channel declares the writes artifact, in no configuration of any other module`() {
        val writes = external("commonMainImplementation", "io.github.johnnycube:talos-kmp-writes")
        assertEquals(emptyList(), ModuleDependencyRules.violations(":data-talos-writes", listOf(writes)))
        assertEquals(
            emptyList(),
            ModuleDependencyRules.violations(
                ":data-talos-writes",
                listOf(external("jvmMainImplementation", "io.github.johnnycube:talos-kmp-client")),
            ),
        )
        listOf(
            "commonMainImplementation",
            "jvmTestImplementation",
            "commonTestImplementation",
            "jvmMainCompileOnly",
        ).forEach { configuration ->
            val violations = ModuleDependencyRules.violations(":data-talos", listOf(writes.copy(configuration = configuration)))
            assertEquals(1, violations.size, configuration)
            assertTrue("Only data-talos-writes may use talos-kmp's writes" in violations.single(), violations.single())
        }
        val platform = external("jvmMainImplementation", "io.github.johnnycube:talos-kmp-writes-jvm")
        assertEquals(1, ModuleDependencyRules.violations(":data-talos", listOf(platform)).size)
        assertEquals(1, ModuleDependencyRules.violations(":app-android", listOf(writes.copy(configuration = "implementation"))).size)
        assertTrue(
            ModuleDependencyRules.isWritesArtifact("talos-kmp-writes") && !ModuleDependencyRules.isWritesArtifact("talos-kmp-writesx"),
        )
    }

    @Test
    fun `the library's fake and its protocol types stay in the tests of the modules that know it`() {
        listOf("talos-kmp-testing", "talos-kmp-protocol", "talos-kmp-testing-jvm", "talos-kmp-protocol-jvm").forEach { name ->
            listOf(":data-talos", ":data-talos-writes").forEach { module ->
                listOf("commonTestImplementation", "jvmTestImplementation").forEach { configuration ->
                    val inTests = external(configuration, "io.github.johnnycube:$name")
                    assertEquals(emptyList(), ModuleDependencyRules.violations(module, listOf(inTests)), "$module $configuration $name")
                }
                listOf("commonMainImplementation", "jvmMainApi", "jvmMainCompileOnly", "jvmMainRuntimeOnly").forEach { configuration ->
                    val shipped = external(configuration, "io.github.johnnycube:$name")
                    val violation = ModuleDependencyRules.violations(module, listOf(shipped)).single()
                    assertTrue("Only tests may use it" in violation, violation)
                }
            }
            // Elsewhere not even in tests, as for every artifact of the library.
            val elsewhere = external("jvmTestImplementation", "io.github.johnnycube:$name")
            assertEquals(1, ModuleDependencyRules.violations(":app-android", listOf(elsewhere)).size)
        }
    }
}
