package io.github.johnnycube.poctos.buildlogic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The write fence's classpath rule and the gateways' target rule. The same in pock8s and poctos. */
class CompileClasspathRulesTest {
    private val repository = File("/repo")
    private val flag = "-Xsome-level=QUIET:error"

    private fun project(name: String, variant: String = "jvmApiElements", capability: String = "io.github.johnnycube.app:$name") =
        ResolvedModule("io.github.johnnycube.app:$name", ":", ":$name", listOf(variant), listOf(capability))

    private fun artifact(file: String, project: String, variant: String = "jvmApiElements") =
        ResolvedArtifact(file, ": :$project", ":", ":$project", variant)

    private fun library(file: String, component: String) = ResolvedArtifact(file, component, null, null, "jvmApiElements-published")

    private val client =
        ResolvedModule("io.github.johnnycube:talos-kmp-client", null, null, listOf("jvmApiElements-published"), emptyList())

    /** talos-kmp's writes artifact as the included build substitutes it: a project of another build, same coordinates. */
    private val substitutedWrites =
        ResolvedModule("io.github.johnnycube:talos-kmp-writes", ":talos-kmp", ":talos-kmp-writes", listOf("jvmApiElements"), emptyList())

    private val domainJar = "/repo/domain/build/libs/domain-jvm.jar"
    private val clientJar =
        "/home/u/.gradle/caches/modules-2/files-2.1/io.github.johnnycube/talos-kmp-client/0.2.0/x/talos-kmp-client-jvm-0.2.0.jar"

    private fun compilation(
        name: String = "jvm/main",
        main: Boolean = true,
        modules: List<ResolvedModule> = listOf(project("domain"), client),
        files: List<String> = listOf(domainJar, clientJar),
        arguments: List<String> = listOf(flag),
        artifacts: List<ResolvedArtifact> =
            listOf(artifact(domainJar, "domain"), library(clientJar, "io.github.johnnycube:talos-kmp-client")),
    ) = CompilationClasspath(name, main, modules, files, arguments, artifacts)

    private val context = FenceContext(
        repository = repository,
        modules = listOf("domain", "domain-testing", "data-talos", "data-talos-writes", "ui-kit", "feature-a", "app-android")
            .associateWith { repository.resolve(it) },
        writesModule = "data-talos-writes",
        writeMarker = "lib.writes.WriteMarker",
        fixtureMarker = "app.testing.FixtureMarker",
        confirmationMarker = "app.guard.ConfirmationMarker",
        confirmationModule = "ui-kit",
        suppressionFlag = flag,
        mainOutputs = mapOf(
            "domain" to
                listOf(File("/repo/domain/build/classes/kotlin/jvm/main"), File("/repo/domain/build/classes/kotlin/metadata/commonMain")),
            "data-talos" to listOf(File("/repo/data-talos/build/classes/kotlin/jvm/main")),
            "feature-a" to listOf(File("/repo/feature-a/build/classes/kotlin/metadata/commonMain")),
        ),
        mainArchives = mapOf(
            "domain" to listOf(File(domainJar)),
            "domain-testing" to listOf(File("/repo/domain-testing/build/libs/domain-testing-jvm.jar")),
        ),
        platformRoots = listOf(File("/home/u/Sdk/platforms"), File("/home/u/Sdk/build-tools")),
        mainVariants = setOf("jvmApiElements", "jvmRuntimeElements", "androidApiElements", "metadataApiElements"),
        holdsWrites = { it.name == "renamed.jar" || it.path.endsWith("/plain/classes") },
    )

    private fun violations(module: String, vararg compilations: CompilationClasspath) =
        CompileClasspathRules.violations(module, compilations.toList(), context)

    @Test
    fun `today's shapes pass`() {
        assertEquals(emptyList(), violations("data-talos", compilation()))
        // A test compilation reads its own main output and the test fixtures, and gets the fixtures' marker.
        val test = compilation(
            name = "jvm/test",
            main = false,
            modules = listOf(project("domain"), project("domain-testing"), client),
            files = listOf("/repo/data-talos/build/classes/kotlin/jvm/main", "/repo/domain-testing/build/libs/domain-testing-jvm.jar"),
            arguments = listOf(flag, "-opt-in=app.testing.FixtureMarker"),
        )
        assertEquals(emptyList(), violations("data-talos", test))
        // A shared source set's metadata reads its own output, the libraries Kotlin transformed for it and a dependency's
        // metadata; an app its R classes and a library's compile jar.
        val metadata = compilation(
            name = "metadata/commonMain",
            files = listOf(
                "/repo/feature-a/build/classes/kotlin/metadata/commonMain",
                "/repo/feature-a/build/kotlinTransformedMetadataLibraries/commonMain/org.jetbrains.kotlinx-kotlinx-coroutines-core-commonMain.klib",
                "/repo/domain/build/classes/kotlin/metadata/commonMain/klib/domain_commonMain",
            ),
            artifacts = emptyList(),
        )
        assertEquals(emptyList(), violations("feature-a", metadata))
        val classesJar =
            "/repo/feature-a/build/intermediates/compile_library_classes_jar/androidMain/bundleAndroidMainClassesToCompileJar/classes.jar"
        val app = compilation(
            name = "android/debug",
            modules = listOf(project("feature-a", "androidApiElements"), project("domain-testing")),
            files = listOf("/repo/app-android/build/intermediates/compile_r_class_jar/debug/generateDebugRFile/R.jar", classesJar),
            artifacts = listOf(artifact(classesJar, "feature-a", "androidApiElements")),
        )
        assertEquals(emptyList(), violations("app-android", app))
    }

    @Test
    fun `every compilation gets the suppression flag and no argument the fence does not know`() {
        assertEquals(listOf("jvm/main does not get $flag"), violations("data-talos", compilation(arguments = listOf("-opt-in=a.B"))))
        assertEquals(
            listOf("jvm/test does not get $flag"),
            violations("data-talos", compilation(name = "jvm/test", main = false, arguments = emptyList())),
        )
        listOf("-Xsome-level=QUIET:warning", "-Xsome-level=OTHER:error", "-nowarn", "-Xunknown").forEach { other ->
            val found = violations("data-talos", compilation(arguments = listOf(flag, other)))
            assertEquals(listOf("jvm/main gets $other, which the fence does not know: it might lower $flag"), found, other)
        }
        CompileClasspathRules.ARGUMENTS.forEach {
            assertEquals(emptyList(), violations("data-talos", compilation(arguments = listOf(flag, it))), it)
        }
    }

    @Test
    fun `the writes artifact belongs to the write channel, by identity and under substitution`() {
        val withWrites = compilation(modules = listOf(project("domain"), client, substitutedWrites))
        assertEquals(emptyList(), violations("data-talos-writes", withWrites))
        val found = violations("data-talos", withWrites)
        assertEquals(1, found.size, "$found")
        assertTrue(
            "resolves the writes artifact (io.github.johnnycube:talos-kmp-writes, project :talos-kmp-writes of build :talos-kmp)" in
                found.single(),
            found.single(),
        )
        // From a repository, as a platform artifact, as a project of an included build under another group, or as a
        // renamed project that substitutes what the dependents requested.
        val published =
            ResolvedModule("io.github.johnnycube:talos-kmp-writes-jvm", null, null, listOf("jvmApiElements-published"), emptyList())
        val renamed = ResolvedModule("org.example:writes", ":lib", ":talos-kmp-writes", listOf("jvmApiElements"), emptyList())
        val substitutedByARenamedProject = ResolvedModule(
            "io.github.johnnycube:w",
            ":lib",
            ":w",
            listOf("jvmApiElements"),
            emptyList(),
            listOf("io.github.johnnycube:talos-kmp-writes:0.3.0"),
        )
        listOf(published, renamed, substitutedByARenamedProject).forEach {
            assertEquals(1, violations("feature-a", compilation(modules = listOf(project("domain"), it))).size, "$it")
        }
        // In a test compilation too.
        assertEquals(1, violations("data-talos", compilation(name = "jvm/test", main = false, modules = listOf(substitutedWrites))).size)
    }

    @Test
    fun `a file that holds the writes is refused whatever its name`() {
        listOf(
            "/elsewhere/talos-kmp/talos-kmp-writes/build/libs/talos-kmp-writes-jvm-0.3.0.jar",
            "/home/u/.gradle/caches/talos-kmp-writes-0.3.0.jar",
            "/elsewhere/talos-kmp/talos-kmp-writes/build/classes/kotlin/jvm/main",
            // A renamed jar and a plain class folder that hold the writes package.
            "/home/u/.gradle/caches/renamed.jar",
            "/home/u/.gradle/caches/plain/classes",
        ).forEach { file ->
            val compilation = compilation(name = "jvm/test", main = false, files = listOf(file))
            assertEquals(1, violations("data-talos", compilation).size, file)
            assertEquals(emptyList(), violations("data-talos-writes", compilation), file)
        }
    }

    @Test
    fun `the write marker belongs to the write channel`() {
        val marked = compilation(arguments = listOf(flag, "-opt-in=lib.writes.WriteMarker"))
        assertEquals(emptyList(), violations("data-talos-writes", marked))
        assertEquals(1, violations("data-talos", marked).size)
        assertEquals(1, violations("feature-a", marked.copy(main = false, name = "desktop/test")).size)
    }

    @Test
    fun `the test fixtures' marker stays out of every main compilation, whatever its task is named`() {
        val fixture = listOf(flag, "-opt-in=app.testing.FixtureMarker")
        assertEquals(1, violations("feature-a", compilation(name = "desktopTest/main", arguments = fixture)).size)
        assertEquals(1, violations("app-android", compilation(name = "android/release", arguments = fixture)).size)
        assertEquals(emptyList(), violations("app-android", compilation(name = "android/debugUnitTest", main = false, arguments = fixture)))
    }

    /** Only the confirmation sheet's module makes confirmations in main code; every test may. */
    @Test
    fun `the confirmation marker belongs to the confirmation sheet's module and the tests`() {
        val marked = listOf(flag, "-opt-in=app.guard.ConfirmationMarker")
        assertEquals(emptyList(), violations("ui-kit", compilation(name = "desktop/main", arguments = marked)))
        assertEquals(emptyList(), violations("ui-kit", compilation(name = "android/main", arguments = marked)))
        listOf("feature-a", "app-android", "domain", "domain-testing", "data-talos-writes").forEach { module ->
            val found = violations(module, compilation(name = "desktop/main", arguments = marked))
            assertEquals(1, found.size, "$module: $found")
            assertTrue("only ui-kit's confirmation sheet may" in found.single(), found.single())
        }
        // A main compilation named like no test, an Android variant's included.
        assertEquals(1, violations("app-android", compilation(name = "android/debug", arguments = marked)).size)
        assertEquals(1, violations("feature-a", compilation(name = "metadata/commonMain", arguments = marked)).size)
        // The root build file gives it to every test compilation, by the compilation's own name.
        listOf("desktop/test", "android/debugUnitTest", "android/debugAndroidTest", "jvm/test").forEach { name ->
            assertEquals(emptyList(), violations("feature-a", compilation(name = name, main = false, arguments = marked)), name)
        }
    }

    @Test
    fun `a main compilation reads only what it can explain, wherever it lies`() {
        listOf(
            // Test output packed into a jar of the module's build output, by any name.
            "/repo/domain/build/libs/domain-helpers.jar",
            "/repo/domain/build/classes/kotlin/jvm/test",
            "/repo/domain/build/intermediates/javac/debugUnitTest/classes",
            // A file dependency in the module itself, or outside the repository and the caches.
            "/repo/domain/libs/helpers.jar",
            "/tmp/copied/test-classes",
            "/repo/build/classes/kotlin/jvm/main",
            // A main output of a module the compilation does not depend on.
            "/repo/feature-a/build/classes/kotlin/metadata/commonMain",
            // The app's R classes of a test variant.
            "/repo/data-talos/build/intermediates/compile_r_class_jar/debugUnitTest/R.jar",
        ).forEach { file ->
            val found = violations("data-talos", compilation(files = listOf(domainJar, clientJar, file)))
            assertEquals(
                listOf("jvm/main compiles against $file, which is no resolved artifact and no main output of a module it depends on"),
                found,
                file,
            )
            // A test compilation may read it.
            assertEquals(emptyList(), violations("data-talos", compilation(name = "jvm/test", main = false, files = listOf(file))), file)
        }
        // A file is not explained by an artifact of a test variant or by a file dependency, which has no component.
        val helpers = "/repo/domain/build/libs/domain-helpers.jar"
        listOf(artifact(helpers, "domain", "jvmTestElements"), ResolvedArtifact(helpers, "", null, null, "local file")).forEach {
            assertEquals(1, violations("data-talos", compilation(files = listOf(helpers), artifacts = listOf(it))).size, "$it")
        }
    }

    /**
     * A build file adds test output to a project's own main variant as an extra outgoing artifact. The
     * artifact resolves from `jvmApiElements` like the jar, so a project of this build explains a file only as a main
     * output: its class folders or an archive its main targets' own tasks pack. A project of an included build still
     * explains its resolved artifacts.
     */
    @Test
    fun `a project's extra artifact on its main variant explains nothing`() {
        listOf(
            "/repo/domain/build/classes/kotlin/jvm/test",
            "/repo/domain/build/libs/domain-test.jar",
            "/repo/domain/build/libs/extra.jar",
        ).forEach { extra ->
            val found = violations(
                "data-talos",
                compilation(files = listOf(domainJar, clientJar, extra), artifacts = compilation().artifacts + artifact(extra, "domain")),
            )
            assertEquals(
                listOf("jvm/main compiles against $extra, which is no resolved artifact and no main output of a module it depends on"),
                found,
                extra,
            )
        }
        val included = "/talos-kmp/talos-kmp-client/build/libs/talos-kmp-client-jvm.jar"
        val fromIncluded = ResolvedArtifact(included, ":talos-kmp :talos-kmp-client", ":talos-kmp", ":talos-kmp-client", "jvmApiElements")
        assertEquals(
            emptyList(),
            violations(
                "data-talos",
                compilation(files = listOf(domainJar, included), artifacts = listOf(artifact(domainJar, "domain"), fromIncluded)),
            ),
        )
    }

    /** Of a platform's folders, only its libraries explain a file, not anything put beside them. */
    @Test
    fun `a platform explains only its own libraries`() {
        val konan = "/home/u/.konan/kotlin-native-prebuilt-linux-x86_64-2.5.0"
        listOf(
            "/home/u/Sdk/platforms/android-36/android.jar",
            "/home/u/Sdk/build-tools/36.0.0/core-lambda-stubs.jar",
        ).forEach { assertEquals(emptyList(), violations("data-talos", compilation(files = listOf(domainJar, it))), it) }
        listOf(
            // No module compiles for Kotlin/Native.
            "$konan/klib/platform/ios_arm64/org.jetbrains.kotlin.native.platform.Foundation",
            "$konan/klib/common/stdlib",
            "/home/u/Sdk/platforms/helpers.jar",
            "/home/u/Sdk/platforms/android-36/optional/org.apache.http.legacy.jar",
            "/home/u/Sdk/build-tools/36.0.0/lib/d8.jar",
            "/home/u/Sdk/build-tools/core-lambda-stubs.jar",
        ).forEach { assertEquals(1, violations("data-talos", compilation(files = listOf(domainJar, it))).size, it) }
    }

    @Test
    fun `a main compilation resolves another module only through its main variant`() {
        val fixtures = project("domain", "jvmTestFixturesApiElements", "io.github.johnnycube.app:domain-test-fixtures")
        val found = violations("data-talos", compilation(modules = listOf(fixtures, client)))
        assertEquals(1, found.size, "$found")
        assertTrue("not one of its main variants with its own capability" in found.single(), found.single())
        assertEquals(1, violations("data-talos", compilation(modules = listOf(project("domain", "testElements"), client))).size)
        // A custom variant, under another capability or the project's own, and a main
        // variant under another capability; by its full group and name, not the name alone.
        listOf(
            project("domain", "helperElements", "evil:domain"),
            project("domain", "helperElements"),
            project("domain", "jvmApiElements", "evil:domain"),
        ).forEach { assertEquals(1, violations("data-talos", compilation(modules = listOf(it, client))).size, "$it") }
    }

    @Test
    fun `gradle's caches explain only resolved artifacts and what transforms made of them`() {
        val copied = "/home/u/.gradle/caches/9.9.3/transforms/0123/transformed/helpers.jar"
        val found = violations("data-talos", compilation(files = listOf(domainJar, clientJar, copied)))
        assertEquals(
            listOf("jvm/main compiles against $copied, which is no resolved artifact and no main output of a module it depends on"),
            found,
        )
        val transformed = "/home/u/.gradle/caches/9.9.3/transforms/4567/transformed/material3-api.jar"
        val android = compilation(
            files = listOf(domainJar, clientJar, transformed),
            artifacts = compilation().artifacts + library(transformed, "androidx.compose.material3:material3"),
        )
        assertEquals(emptyList(), violations("data-talos", android))
        // An artifact's variant as Gradle displays it: the configuration counts, a bare project names none.
        val displayed =
            compilation(artifacts = listOf(artifact(domainJar, "domain", "configuration ':domain:jvmApiElements' variant 'classes'")))
        assertEquals(emptyList(), violations("data-talos", displayed.copy(files = listOf(domainJar))))
        val packed = "/talos-kmp/talos-kmp-client/build/libs/talos-kmp-client-jvm.jar"
        val bare =
            compilation(
                artifacts = listOf(
                    ResolvedArtifact(
                        packed,
                        ":talos-kmp :talos-kmp-client",
                        ":talos-kmp",
                        ":talos-kmp-client",
                        "project ':talos-kmp-client'",
                    ),
                ),
            )
        assertEquals(1, violations("data-talos", bare.copy(files = listOf(packed))).size)
        // A project's artifact of a variant that is not a main one explains nothing.
        val helpers = "/repo/domain/build/libs/helpers.jar"
        val custom = compilation(files = listOf(helpers), artifacts = listOf(artifact(helpers, "domain", "helperElements")))
        assertEquals(1, violations("data-talos", custom).size)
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
    fun `the content scan finds the writes package in a jar and in a folder`() {
        val folder = kotlin.io.path.createTempDirectory("package-content").toFile()
        try {
            val classes = folder.resolve("classes").apply { resolve("lib/writes").mkdirs() }
            val klib = folder.resolve("klib").apply { resolve("default/linkdata/package_lib.writes").mkdirs() }
            val other = folder.resolve("other").apply { resolve("lib/reads").mkdirs() }
            val jar = folder.resolve("renamed.jar")
            java.util.zip.ZipOutputStream(jar.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("lib/writes/Writer.class"))
                zip.closeEntry()
            }
            assertTrue(PackageContent.holds(classes, "lib.writes"))
            assertTrue(PackageContent.holds(klib, "lib.writes"))
            assertTrue(PackageContent.holds(jar, "lib.writes"))
            assertTrue(!PackageContent.holds(other, "lib.writes"))
            assertTrue(!PackageContent.holds(jar, "lib.reads"))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `gateways build for the JVM alone`() {
        listOf("jvm" to "jvm", "metadata" to "common").forEach { (target, type) ->
            assertEquals(null, GatewayTargetRules.violation(":data-talos", ModuleKind.DATA_TALOS, target, type))
            assertEquals(null, GatewayTargetRules.violation(":data-talos-writes", ModuleKind.DATA_TALOS_WRITES, target, type))
        }
        listOf(
            "iosArm64" to "native",
            "linuxX64" to "native",
            "android" to "androidJvm",
            "js" to "js",
            "wasmJs" to "wasm",
        ).forEach { (target, type) ->
            assertTrue(GatewayTargetRules.violation(":data-talos", ModuleKind.DATA_TALOS, target, type)!!.contains("'$target'"), target)
            assertTrue(GatewayTargetRules.violation(":data-talos-writes", ModuleKind.DATA_TALOS_WRITES, target, type) != null, target)
            assertEquals(null, GatewayTargetRules.violation(":domain", ModuleKind.DOMAIN, target, type), target)
        }
    }
}
