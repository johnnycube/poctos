package io.github.johnnycube.poctos.buildlogic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The write fence's classpath rule and the gateways' target rule (M4-5). The same in pock8s and poctos. */
class CompileClasspathRulesTest {
    private val repository = File("/repo")
    private val modules = listOf("domain", "domain-testing", "data-talos", "data-talos-writes", "feature-a", "app-android")
        .associateWith { repository.resolve(it) }

    private fun project(name: String, variant: String = "jvmApiElements", capability: String = "io.github.johnnycube.app:$name") =
        ResolvedModule("io.github.johnnycube.app:$name", ":", ":$name", listOf(variant), listOf(capability))

    private val client = ResolvedModule("io.github.johnnycube:talos-kmp-client", null, null, listOf("jvmApiElements-published"), emptyList())

    /** talos-kmp's writes artifact as the included build substitutes it: a project of another build, same coordinates. */
    private val substitutedWrites = ResolvedModule("io.github.johnnycube:talos-kmp-writes", ":talos-kmp", ":talos-kmp-writes", listOf("jvmApiElements"), emptyList())

    private fun compilation(
        name: String = "jvm/main",
        main: Boolean = true,
        modules: List<ResolvedModule> = listOf(project("domain"), client),
        files: List<String> = listOf("/repo/domain/build/libs/domain-jvm.jar", "/cache/talos-kmp-client-jvm-0.2.0.jar"),
        arguments: List<String> = emptyList(),
    ) = CompilationClasspath(name, main, modules, files, arguments)

    private fun violations(module: String, vararg compilations: CompilationClasspath) = CompileClasspathRules.violations(
        module = module,
        repository = repository,
        modules = modules,
        compilations = compilations.toList(),
        writesModule = "data-talos-writes",
        writeMarker = "lib.writes.WriteMarker",
        fixtureMarker = "app.testing.FixtureMarker",
    )

    @Test
    fun `today's shapes pass`() {
        assertEquals(emptyList(), violations("data-talos", compilation()))
        // A test compilation reads its own main output and the test fixtures, and gets the fixtures' marker.
        val test = compilation(
            name = "jvm/test", main = false,
            modules = listOf(project("domain"), project("domain-testing"), client),
            files = listOf("/repo/data-talos/build/classes/kotlin/jvm/main", "/repo/domain-testing/build/libs/domain-testing-jvm.jar"),
            arguments = listOf("-opt-in=app.testing.FixtureMarker"),
        )
        assertEquals(emptyList(), violations("data-talos", test))
        // A shared source set's metadata reads its parents' output and the libraries Kotlin transformed for it; an app its R
        // classes and the Android libraries' compile jars.
        val metadata = compilation(
            name = "metadata/iosMain",
            files = listOf(
                "/repo/feature-a/build/classes/kotlin/metadata/commonMain",
                "/repo/feature-a/build/kotlinTransformedMetadataLibraries/commonMain/org.jetbrains.kotlinx-kotlinx-coroutines-core-commonMain.klib",
                "/repo/domain/build/classes/kotlin/metadata/iosMain/klib/domain_iosMain",
            ),
        )
        assertEquals(emptyList(), violations("feature-a", metadata))
        val app = compilation(
            name = "android/debug",
            modules = listOf(project("feature-a", "androidApiElements"), project("domain-testing")),
            files = listOf(
                "/repo/app-android/build/intermediates/compile_r_class_jar/debug/generateDebugRFile/R.jar",
                "/repo/feature-a/build/intermediates/compile_library_classes_jar/androidMain/bundleAndroidMainClassesToCompileJar/classes.jar",
                "/repo/domain-testing/build/libs/domain-testing-jvm.jar",
            ),
        )
        assertEquals(emptyList(), violations("app-android", app))
    }

    @Test
    fun `the writes artifact belongs to the write channel, by identity and under substitution`() {
        val withWrites = compilation(modules = listOf(project("domain"), client, substitutedWrites))
        assertEquals(emptyList(), violations("data-talos-writes", withWrites))
        val found = violations("data-talos", withWrites)
        assertEquals(1, found.size, "$found")
        assertTrue("resolves the writes artifact (io.github.johnnycube:talos-kmp-writes, project :talos-kmp-writes of build :talos-kmp)" in found.single(), found.single())
        // From a repository, as a platform artifact, or as a project of an included build under another group.
        val published = ResolvedModule("io.github.johnnycube:talos-kmp-writes-jvm", null, null, listOf("jvmApiElements-published"), emptyList())
        val renamed = ResolvedModule("org.example:writes", ":lib", ":talos-kmp-writes", listOf("jvmApiElements"), emptyList())
        listOf(published, renamed).forEach { assertEquals(1, violations("feature-a", compilation(modules = listOf(project("domain"), it))).size, "$it") }
        // In a test compilation too.
        assertEquals(1, violations("data-talos", compilation(name = "jvm/test", main = false, modules = listOf(substitutedWrites))).size)
    }

    @Test
    fun `a file of the writes artifact no dependency explains fails`() {
        listOf(
            "/elsewhere/talos-kmp/talos-kmp-writes/build/libs/talos-kmp-writes-jvm-0.3.0.jar",
            "/cache/talos-kmp-writes-0.3.0.jar",
            "/elsewhere/talos-kmp/talos-kmp-writes/build/classes/kotlin/jvm/main",
        ).forEach { file ->
            assertEquals(1, violations("data-talos", compilation(files = listOf(file))).size, file)
            assertEquals(emptyList(), violations("data-talos-writes", compilation(files = listOf(file))), file)
        }
    }

    @Test
    fun `the write marker belongs to the write channel`() {
        val marked = compilation(arguments = listOf("-opt-in=lib.writes.WriteMarker"))
        assertEquals(emptyList(), violations("data-talos-writes", marked))
        assertEquals(1, violations("data-talos", marked).size)
        assertEquals(1, violations("feature-a", marked.copy(main = false, name = "desktop/test")).size)
        assertEquals(1, violations("data-talos", compilation(arguments = listOf("-Xopt-in=lib.writes.WriteMarker"))).size)
    }

    @Test
    fun `the test fixtures' marker stays out of every main compilation, whatever its task is named`() {
        val fixture = listOf("-opt-in=app.testing.FixtureMarker")
        assertEquals(1, violations("feature-a", compilation(name = "desktopTest/main", arguments = fixture)).size)
        assertEquals(1, violations("app-android", compilation(name = "android/release", arguments = fixture)).size)
        assertEquals(emptyList(), violations("app-android", compilation(name = "android/debugUnitTest", main = false, arguments = fixture)))
    }

    @Test
    fun `compiled test classes never reach a main classpath`() {
        mapOf(
            "/repo/domain/build/classes/kotlin/jvm/test" to "test output of domain",
            "/repo/domain/build/classes/kotlin/jvm/test/io/A.class" to "test output of domain",
            "/repo/domain/build/libs/domain-test.jar" to "test output of domain",
            "/repo/domain/build/libs/domain-jvm-tests.jar" to "test output of domain",
            "/repo/domain/build/intermediates/javac/debugUnitTest/classes" to "test output of domain",
            "/repo/domain/build/classes/kotlin/metadata/commonTest" to "test output of domain",
            "/repo/data-talos/build/classes/kotlin/jvm/test" to "test output of data-talos",
            "/repo/domain/src/jvmTest/kotlin" to "in domain, but not in its build output",
            "/repo/domain/libs/helpers.jar" to "in domain, but not in its build output",
            "/repo/build/classes/kotlin/jvm/test" to "in the repository, but in no module",
            "/repo/build-logic/build/libs/build-logic.jar" to "in the repository, but in no module",
            "/repo/feature-a/build/libs/feature-a-jvm.jar" to "the output of feature-a, which the compilation does not depend on",
        ).forEach { (file, why) ->
            val found = violations("data-talos", compilation(files = listOf(file)))
            assertEquals(listOf("jvm/main compiles against $file: $why"), found, file)
            // A test compilation may read test output.
            assertEquals(emptyList(), violations("data-talos", compilation(name = "jvm/test", main = false, files = listOf(file))), file)
        }
    }

    @Test
    fun `a main compilation resolves another module only through its main variant`() {
        val fixtures = project("domain", "jvmTestFixturesApiElements", "io.github.johnnycube.app:domain-test-fixtures")
        val found = violations("data-talos", compilation(modules = listOf(fixtures)))
        assertEquals(1, found.size, "$found")
        assertTrue("not its main variant" in found.single(), found.single())
        assertEquals(1, violations("data-talos", compilation(modules = listOf(project("domain", "testElements")))).size)
    }

    @Test
    fun `words like test are told apart`() {
        listOf("test", "jvmTest", "testFixtures", "domain-test.jar", "x_tests", "commonTest", "debugUnitTest", "TEST").forEach {
            assertTrue(CompileClasspathRules.isTestNamed(it), it)
        }
        listOf("latest", "domain-testing-jvm.jar", "main", "attestation", "contest.jar", "commonMain").forEach {
            assertTrue(!CompileClasspathRules.isTestNamed(it), it)
        }
    }

    @Test
    fun `gateways build for the JVM alone`() {
        listOf("jvm" to "jvm", "metadata" to "common").forEach { (target, type) ->
            assertEquals(null, GatewayTargetRules.violation(":data-talos", ModuleKind.DATA_TALOS, target, type))
            assertEquals(null, GatewayTargetRules.violation(":data-talos-writes", ModuleKind.DATA_TALOS_WRITES, target, type))
        }
        listOf("iosArm64" to "native", "linuxX64" to "native", "android" to "androidJvm", "js" to "js", "wasmJs" to "wasm").forEach { (target, type) ->
            assertTrue(GatewayTargetRules.violation(":data-talos", ModuleKind.DATA_TALOS, target, type)!!.contains("'$target'"), target)
            assertTrue(GatewayTargetRules.violation(":data-talos-writes", ModuleKind.DATA_TALOS_WRITES, target, type) != null, target)
            assertEquals(null, GatewayTargetRules.violation(":domain", ModuleKind.DOMAIN, target, type), target)
        }
    }
}
