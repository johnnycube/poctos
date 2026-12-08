package io.github.johnnycube.poctos.domain

import io.github.johnnycube.poctos.domain.testing.KotlinSource
import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The domain's half of "only through `SendMachineWrite`" (CONTRIBUTING.md, product rules), checked on the sources.
 *
 * The compiler keeps everything outside `domain` away: a ticket's constructor, `WriteWindow.open` and `ticket` are
 * internal, and [noModuleSuppressesTheVisibilityChecks] makes sure no module talks the compiler out of that. This test
 * keeps the inside narrow, so a later use case cannot mint a ticket, open a window or reach the write port on the side.
 * `data-talos` has the other half: only its write adapter calls the library's writes, and only with a ticket.
 *
 * The rules match names, not call shapes: a constructor reference (`::WriteTicket`), an alias (`val port =
 * session.writes`), a scope function (`with(session) { writes }`) or a member reference count like a call.
 */
class WriteGateArchitectureTest {
    private val module = File(".")
    /** Every Kotlin file of the module outside its tests, by its path in the package (`write/WriteWindow.kt`). */
    private val sources: Map<String, String> = ShippedSources.files(module.canonicalFile)
        .associate { file ->
            val path = file.relativeTo(module.canonicalFile).invariantSeparatorsPath
            path.replace(Regex("""^src/[^/]+/kotlin/io/github/johnnycube/poctos/domain/"""), "") to code(file.readText())
        }

    private fun filesMatching(pattern: Regex): Set<String> = sources.filterValues { pattern.containsMatchIn(it) }.keys

    @Test
    fun theSourcesAreThere() {
        assertTrue(sources.size > 30, "ran in ${module.absolutePath}")
    }

    @Test
    fun onlyTheWindowMintsTickets() {
        // A call or a constructor reference; the type in a signature or an import does not count.
        assertEquals(setOf("write/WriteWindow.kt"), filesMatching(Regex("""::\s*WriteTicket\b|\bWriteTicket\s*\(""")))
    }

    @Test
    fun onlyTheSendingUseCaseAsksTheWindowForATicket() {
        val windowHolders = filesMatching(Regex("""\bWriteWindow\b""")) - "write/WriteWindow.kt"
        val asking = windowHolders.filter { Regex("""\bticket\b""").containsMatchIn(sources.getValue(it)) }.toSet()
        assertEquals(setOf("usecase/write/SendMachineWrite.kt"), asking)
    }

    @Test
    fun onlyOpenWriteWindowOpensAWindow() {
        val windowHolders = filesMatching(Regex("""\bWriteWindow\b""")) - "write/WriteWindow.kt"
        val opening = windowHolders.filter { OPENS.containsMatchIn(sources.getValue(it)) }.toSet()
        assertEquals(setOf("write/Reauthentication.kt"), opening)
    }

    /** Review of pock8s M4-4: a rule that needs a receiver misses a scope function's bare call. */
    @Test
    fun theOpenScanCatchesEveryShape() {
        val shapes = mapOf(
            "member" to "fun a(window: WriteWindow) = window.open(id, epoch)",
            "reference" to "val go = window::open",
            "with" to "fun a(window: WriteWindow) = with(window) { open(id, epoch) }",
            "run" to "fun a(window: WriteWindow) = window.run { open(id, epoch) }",
            "apply" to "fun a(window: WriteWindow) = window.apply { open (id, epoch) }",
        )
        shapes.forEach { (shape, text) -> assertTrue(OPENS.containsMatchIn(code(text)), shape) }
        assertFalse(OPENS.containsMatchIn(code("suspend fun a() = sessions.open(id).also { window.isOpen(id) }")))
    }

    /**
     * Reflection gets past every text scan and past `internal` too: an internal member is public in the bytecode under
     * a mangled name, so `WriteWindow::class.java.methods.first { … }` opens a window and a nested class's constructor
     * builds a held confirmation, from strings no scan reads (review R2-2, run as a probe). So does a getter taken as a
     * function reference (`Class<*>::getMethods`, R3-1) and a `ServiceLoader` with a provider file naming a nested class
     * (R3-2). No shipped source reflects today, and none may; nor may Java sources, as Java does not see `internal` at
     * all.
     */
    @Test
    fun noMainCodeReflects() {
        val repository = module.canonicalFile.parentFile
        val scanned = mainSources(repository, except = emptySet(), extensions = setOf("kt", "java")).toList()
        val reflecting = scanned
            .filter { it.extension == "java" || REFLECTION.containsMatchIn(code(it.readText())) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
        val paths = scanned.map { it.relativeTo(repository).invariantSeparatorsPath }
        assertTrue(paths.any { it.startsWith("app-android/src/main/") } && paths.any { it.startsWith("build-logic/") }, "all is scanned")
        assertEquals(emptyList(), reflecting)
    }

    @Test
    fun theReflectionScanSeesEveryWayIn() {
        val shapes = listOf(
            // The review's probe (R2-2), as it compiled and ran.
            "WriteWindow::class.java.methods.first { it.name.startsWith(\"op\" + \"en\") && it.parameterCount == 2 }.invoke(w, c, e)",
            "Confirmation::class.java.classes.first { it.simpleName == \"He\" + \"ld\" }.constructors.first().newInstance(null)",
            // pock8s's rows.
            "val c = Class.forName(\"io.github.johnnycube.poctos.domain.write.WriteTicket\")",
            "val k = WriteTicket::class.java.declaredConstructors.single()",
            "val m = type.declaredMethods",
            "val f = type.getDeclaredFields()",
            "val c = ticket.javaClass.getDeclaredMethod(\"claim\")",
            "val c = window.javaClass.methods.first { it.name.startsWith(\"open\") }",
            "val c = WriteTicket::class.java.constructors.first()",
            "val c = WriteTicket::class.constructors.first()",
            "val c = WriteWindow::class.members.first()",
            "val c = WriteTicket::class.java.getConstructor()",
            "fun a(c: java.lang.reflect.Constructor<*>) = c.apply { isAccessible = true }",
            "fun a(m: Method) { m.setAccessible(true) }",
            "constructor.isAccessible = true",
            "import java.lang.reflect.Method",
            "import kotlin.reflect.full.primaryConstructor",
            "import kotlin.reflect.jvm.isAccessible",
            "import java.lang.invoke.MethodHandles",
            "val l = MethodHandles.lookup()",
            "val u = sun.misc.Unsafe::class",
            "val u = theUnsafe as Unsafe",
            "val i = WriteTicket::class.java.newInstance()",
            // The review's additions: nested classes, and the getters' other spellings.
            "val n = Confirmation::class.nestedClasses",
            "val n = type.classes",
            "val n = type.getClasses()",
            "val m = type.getMethods()",
            "val f = type.getField(\"x\")",
            "val f = type.fields",
            // A class object kept, handled in a scope function or reached from Java's side.
            "val k = WriteWindow::class",
            "val k = WriteWindow::class.java",
            "fun a() = with(WriteWindow::class.java) { methods.first() }",
            "fun a() = with(Confirmation::class) { sealedSubclasses }",
            "fun a() = (WriteWindow::class).members",
            "fun a() = WriteWindow::class.let { it.members }",
            "fun a(c: Class<*>) = c.kotlin.members",
            "fun a(c: Class<*>) = with(c) { newInstance() }",
            "val o = Confirmation::class.objectInstance",
            "val c = loader.loadClass(\"x\")",
            "import kotlin.reflect.KClass",
            "val t = kotlin.reflect.typeOf<WriteWindow>()",
            "import jdk.internal.misc.Unsafe",
            // Review R3-1: the getter by its own name as a function reference, on a class handed in as an argument.
            "private val listing = Class<*>::getMethods",
            "internal fun reach(type: Class<*>, target: Any, cluster: String): Any? = listing(type)",
            "val n = KClass<*>::nestedClasses",
            "val m = WriteWindow::class.let(KClass<*>::members)",
            "fun a(k: KClass<*>) = k",
            "fun a(k: Class<out Any>) = k",
            "fun a(c: Any) = (c as Class<*>)",
            "val g = java.lang.Class::getDeclaredConstructors",
            "val f = Class<*>::forName",
            "val m = ::methods",
            "val m = Type::declaredMethods",
            "val n = type.getDeclaredClasses",
            "val m = type.getMethod",
            // Review R3-2: a provider named in a resource file, loaded by its interface.
            "val loader = ServiceLoader.load(Confirmation::class.java)",
            "import java.util.ServiceLoader",
        )
        shapes.forEach { assertTrue(REFLECTION.containsMatchIn(code(it)), it) }
        // What shipped code does today: a class for a service or a key spec, a factory, annotations, a class's name,
        // members of a cluster or of etcd, and names that only look like it.
        listOf(
            "val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return",
            "SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java)",
            "val checkTask = project.tasks.register(TASK_NAME, CheckModuleDependencies::class.java) {",
            "val document = DocumentBuilderFactory.newInstance().apply {",
            "@SingleIn(AppScope::class)\nfun a() = Unit",
            "data class Members(@Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId)",
            "@OptIn(ExperimentalMaterial3Api::class)",
            "else -> failure::class.simpleName?.let(::screaming) ?: \"FAILED\"",
            "return when (val members = session.members(config.defaultNode)) {",
            "listOfNotNull(version, status, etcd?.members, etcd?.status)",
            "Part(etcd.members) { members -> }",
            "val fields = listOf(entry).map { it.encodeToByteArray() }",
            "if (text.none(::isUnsafe)) return text",
            "declaredDependencies.set(project.provider { declaredDependenciesOf(project) })",
            "val locality = parseIpv4(text)?.let(::classifyIpv4)",
            "import org.jetbrains.kotlin.gradle.dsl.JvmTarget",
            "val type = WriteTicket::class.simpleName // Class.forName",
            "val intent = Intent(context, MainActivity::class.java)",
            "sealed interface ClusterRoute : Route",
        ).forEach { assertFalse(REFLECTION.containsMatchIn(code(it)), it) }
    }

    /**
     * Review R3-2: a `META-INF/services` file names a class for `ServiceLoader`, which builds it by reflection, so a
     * nested class of `Confirmation` could be made from a resource file. `ServiceLoader` is forbidden in main code
     * ([REFLECTION]), and no shipped folder holds such a file, the app's included. None does today.
     */
    @Test
    fun noShippedFolderRegistersAService() {
        val repository = module.canonicalFile.parentFile
        val registered = ShippedSources.files(repository, extensions = null)
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .filter { "META-INF/services/" in it }
            .toList()
        assertEquals(emptyList(), registered)
    }

    @Test
    fun onlyTheSendingUseCaseReachesTheWritePort() {
        // `writes` is the session's write port: the gate is the only code that touches it.
        assertEquals(setOf("usecase/write/SendMachineWrite.kt"), filesMatching(Regex("""(?<!val )\bwrites\b""")))
        assertEquals(setOf("port/Sessions.kt", "usecase/write/SendMachineWrite.kt"), filesMatching(Regex("""\bMachineWrites\b""")))
    }

    @Test
    fun onlyTheSendingUseCaseSpendsAConfirmation() {
        assertEquals(setOf("write/WriteDecisions.kt", "usecase/write/SendMachineWrite.kt"), filesMatching(Regex("""\bspend\b""")))
    }

    @Test
    fun everyFunctionOfTheWritePortTakesATicket() {
        val port = sources["port/Sessions.kt"] ?: fail("port/Sessions.kt is gone")
        val writePort = port.substringAfter("interface MachineWrites").substringBefore("companion object")
        val functions = Regex("""fun\s+\w+\(([^)]*)\)""").findAll(writePort).map { it.groupValues[1] }.toList()
        assertTrue(functions.isNotEmpty())
        functions.forEach { parameters -> assertTrue("WriteTicket" in parameters, "MachineWrites function without a ticket: ($parameters)") }
    }

    /**
     * `@Suppress("INVISIBLE_REFERENCE")` and its kin let any module call an internal constructor, a ticket's included.
     * The compiler stops them itself: every Kotlin compilation raises `ERROR_SUPPRESSION` to an error (root build
     * file), and it sees through a name split over a concatenation or kept in a constant. This test keeps that flag in
     * place, keeps the flags that undo it or open a module to another (friend paths) out of the repository, and asks
     * every `@Suppress` to name its warnings in plain literals, so a reader sees what is suppressed. As pock8s's.
     */
    @Test
    fun noModuleSuppressesTheVisibilityChecks() {
        val repository = module.canonicalFile.parentFile
        assertTrue(repository.resolve("settings.gradle.kts").isFile, "ran in ${module.absolutePath}")
        val rootBuild = repository.resolve("build.gradle.kts")
        assertTrue(ERROR_SUPPRESSION_IS_AN_ERROR in rootBuild.readText(), "the root build file must raise ERROR_SUPPRESSION")
        val self = File("src/jvmTest/kotlin/io/github/johnnycube/poctos/domain/WriteGateArchitectureTest.kt").absoluteFile
        val offenders = repository.walkTopDown()
            .onEnter { dir -> dir.name !in SKIPPED_DIRECTORIES }
            .filter { it.isFile && it.extension in setOf("kt", "kts", "properties") && it.absoluteFile != self }
            .filter { file ->
                val text = file.readText().let { if (file == rootBuild) it.replaceFirst(ERROR_SUPPRESSION_IS_AN_ERROR, "") else it }
                suppressesVisibility(text)
            }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .toList()
        assertEquals(emptyList(), offenders)
    }

    /**
     * Review R2-3: a build file that adds a directory to a source set compiles code from anywhere into a module, inside
     * its `internal`, and the scans would not see it if it lay in a folder they skip. So no build file adds a source
     * directory, creates a source set, makes one depend on another, hands sources to a compilation, names a set, a
     * build type or a flavour like a test, or touches a task's running (`enabled`, `onlyIf`, the task graph) or the
     * check itself, but the uses listed in [ALLOWED_SOURCE_FOLDERS]. The root build file, which wires the check, is held
     * to the `srcDir` rule only and is reviewed by hand. The build files are read without comments, strings kept.
     *
     * This is the textual stopgap, and it does not chase names split over strings: build scripts are trusted code, and
     * a change to one needs a human review. The authority is `checkSourceFolders` ([everyModuleChecksItsSourceFolders]).
     */
    @Test
    fun noBuildFileAddsASourceFolder() {
        val repository = module.canonicalFile.parentFile
        val rootBuild = repository.resolve("build.gradle.kts")
        val buildFiles = repository.walkTopDown()
            .onEnter { dir -> dir.name !in SKIPPED_DIRECTORIES }
            .filter { it.isFile && (it.name.endsWith(".gradle.kts") || it.name.endsWith(".gradle")) }
            .toList()
        assertTrue(buildFiles.size > 10 && rootBuild in buildFiles, "read ${buildFiles.size} build files")
        val adding = buildFiles.flatMap { file ->
            val path = file.relativeTo(repository).invariantSeparatorsPath
            val text = file.readText()
            val found = if (file == rootBuild) SOURCE_FOLDER.findAll(code(text)).map { it.value }.toList() else addsSources(text)
            found.map { "$path: $it" }
        }
        assertEquals(ALLOWED_SOURCE_FOLDERS, adding.toSet())
    }

    /**
     * Review R3-3: the authority. `checkSourceFolders` of every module (build-logic, wired in the root build file) judges
     * what its main compilations read, and the root build file runs this test after all of them, with the id of this
     * build. A check that was switched off, skipped or left out leaves no report of this build, and fails here; so does
     * one that found something.
     */
    @Test
    fun everyModuleChecksItsSourceFolders() {
        val repository = module.canonicalFile.parentFile
        val id = System.getProperty("poctos.buildId") ?: fail("poctos.buildId is set by the root build file; run the test through Gradle")
        val modules = repository.walkTopDown()
            .onEnter { dir -> dir.name !in SKIPPED_DIRECTORIES && dir.name != "build-logic" }
            .filter { it.isFile && it.name == "build.gradle.kts" && it.parentFile != repository }
            .map { it.parentFile }
            .toList()
        assertTrue(modules.size > 10, "found ${modules.size} modules in $repository")
        val bad = modules.mapNotNull { dir ->
            val report = dir.resolve("build/reports/source-folders.txt")
            val lines = if (report.isFile) report.readLines() else emptyList()
            val name = dir.relativeTo(repository).invariantSeparatorsPath
            when {
                lines.firstOrNull() != "build-id: $id" -> "$name: no report of this build"
                lines.lastOrNull() != "OK" -> "$name: ${lines.lastOrNull()}"
                else -> null
            }
        }
        assertEquals(emptyList(), bad)
    }

    @Test
    fun theSourceFolderScanSeesEveryWayIn() {
        listOf(
            // The review's proof (R2-3), as it compiled.
            "kotlin { sourceSets.getByName(\"commonMain\").kotlin.srcDir(\"extra\") }",
            "kotlin.srcDirs(\"extra\")",
            "kotlin.srcDirs += file(\"extra\")",
            "java.setSrcDirs(listOf(\"extra\"))",
            "sourceSets.getByName(\"main\").kotlin.directories += \"extra\"",
            "tasks.withType<KotlinCompile>().configureEach { source(\"extra\") }",
            "tasks.named<KotlinCompile>(\"compileKotlinJvm\") { setSource(files(\"extra\")) }",
            "tasks.named<KotlinCompile>(\"compileKotlinJvm\") { sources.from(file(\"extra\")) }",
            "kotlin { sourceSets { jvmMain { kotlin.source(sourceSets.getByName(\"desktopTest\").kotlin) } } }",
            // pock8s's review: a test-named folder compiled into main code without a srcDir.
            "kotlin { sourceSets { val sneakTest by creating { dependsOn(commonMain.get()) }; jvmMain.get().dependsOn(sneakTest) } }",
            "androidComponents { onVariants { it.sources.kotlin?.addStaticSourceDirectory(\"src/sneakTest/kotlin\") } }",
            "androidComponents { onVariants { it.sources.java?.addGeneratedSourceDirectory(task, Generate::outputDir) } }",
            "kotlin.sourceSets.create(\"sneak\")",
            "kotlin { sourceSets { register(\"sneak\") } }",
            "kotlin { sourceSets { maybeCreate(\"sneak\") } }",
            "kotlin.sourceSets.getByName(\"jvmMain\").dependsOn(kotlin.sourceSets.getByName(\"sneak\"))",
            "jvmMain.get().dependsOn(sneak)",
            "android { buildTypes { create(\"sneakTest\") { } } }",
            "android { productFlavors { register(\"freeTest\") } }",
            // Review R3-4: the probe P4 (a set named build, wired through a reference), and a hand at the check.
            "val hiddenSet = kotlin.sourceSets.let { all -> all.create(\"bu\" + \"ild\") }",
            "val link: KotlinSourceSet.(KotlinSourceSet) -> Unit =\n    org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet::dependsOn",
            "kotlin.sourceSets\n    .run { register(\"sneak\") }",
            "tasks.matching { it.name == \"check\" + \"Source\" + \"Folders\" }.configureEach { enabled = false }",
            "tasks.named(\"checkSourceFolders\") { onlyIf { false } }",
            "tasks.named(\"CHECKSOURCEFOLDERS\")",
            "tasks.named(\"x\") { setEnabled(false) }",
            "gradle.taskGraph.whenReady { allTasks.forEach { it.enabled = false } }",
        ).forEach { assertTrue(addsSources(it).isNotEmpty(), it) }
        // What the build files do today.
        listOf(
            "kotlin { sourceSets { commonMain.dependencies { implementation(project(\":domain\")) } } }",
            "kotlin { sourceSets { matching { it.name.endsWith(\"Test\") }.configureEach { } } }",
            "kotlin { sourceSets { getByName(\"desktopTest\").dependencies { } } }",
            "// The licence texts travel in every APK. The repository keeps the one source.\nval a = 1",
            "// Gradle skips the actions of a copy task without source (the unsigned APK)\nval a = 1",
            "val licenceSource = files(ApkLicences.SOURCES.map { rootProject.layout.projectDirectory.dir(it) })",
            "buildTypes { create(\"minified\") { } }",
            "tasks.matching { it.name == \"check\" }.configureEach { dependsOn(verify, index) }",
            "sqldelight { databases { create(\"PoctosDatabase\") { } } }",
            "val copy = tasks.register<LicenceAssets>(\"${'$'}{variant.name}LicenceAssets\") { }",
        ).forEach { assertEquals(emptyList(), addsSources(it), it) }
        assertTrue(SOURCE_FOLDER.containsMatchIn(code("subprojects { kotlin.srcDir(\"extra\") }")))
        assertFalse(SOURCE_FOLDER.containsMatchIn(code("// srcDir(\"extra\")\nval a = \"srcDir\"")))
    }

    /** What the scans read: a directory outside `src` and a set with a new name, but no test set and no output. */
    @Test
    fun theScansReadEveryDirectoryButTheTests() {
        val root = kotlin.io.path.createTempDirectory("shipped").toFile()
        try {
            val files = listOf(
                "mod/extra/A.kt", "mod/src/commonMain/kotlin/B.kt", "mod/src/sneakyMain/kotlin/C.kt", "mod/src/sneaky/kotlin/D.kt",
                "mod/test/E.kt", "mod/src/commonTest/kotlin/F.kt", "mod/src/jvmTest/kotlin/G.kt", "mod/build/H.kt",
                "mod/src/commonMain/build/I.kt", "mod/src/jvmMain/kotlin/J.java", "mod/src/build/kotlin/K.kt", "mod/build.gradle.kts",
                "build/L.kt", "settings.gradle.kts",
            )
            files.forEach { root.resolve(it).apply { parentFile.mkdirs() }.writeText("") }
            // A project's build output is skipped, but a folder named build elsewhere is read (review R3-4's probe).
            assertEquals(
                setOf(
                    "mod/extra/A.kt", "mod/src/commonMain/kotlin/B.kt", "mod/src/sneakyMain/kotlin/C.kt", "mod/src/sneaky/kotlin/D.kt",
                    "mod/test/E.kt", "mod/src/commonMain/build/I.kt", "mod/src/build/kotlin/K.kt",
                ),
                ShippedSources.files(root).map { it.relativeTo(root).invariantSeparatorsPath }.toSet(),
            )
        } finally {
            root.deleteRecursively()
        }
        // build-logic's checkSourceFolders refuses a main compilation's folder that is named like a test set or
        // lies in a skipped folder, by these shapes; so it refuses at least every folder the scans skip.
        ShippedSources.TEST_SETS.forEach { assertTrue(it.endsWith("Test") || it.startsWith("test"), it) }
        ShippedSources.SKIPPED_DIRECTORIES.forEach { assertTrue(it == "build" || it == "node_modules" || it.startsWith("."), it) }
    }

    @Test
    fun theSuppressionScanCatchesEverySpelling() {
        val spellings = listOf(
            "@file:Suppress(\"INVISIBLE_REFERENCE\")",
            "@file:Suppress(\"INVISIBLE\" + \"_REFERENCE\", \"INVISIBLE\" + \"_MEMBER\")",
            "@Suppress(\"INVI\" + \"SIBLE_MEMBER\") fun a() = Unit",
            "@Suppress(HIDE)\nconst val HIDE = \"INVIS\" + \"IBLE_REFERENCE\"",
            "@Suppress(Names.HIDDEN) fun a() = Unit",
            "@get:kotlin.Suppress(\n    \"DEPRECATION\",\n    \"${'$'}{\"INVISIBLE\"}_MEMBER\",\n)",
            "@Suppress(\"INVISIBLE_MEMBER\", \"DEPRECATION\")",
            "import kotlin.Suppress as Quiet",
            "typealias Quiet = kotlin.Suppress",
            "freeCompilerArgs.add(\"-Xfriend-paths=../domain\")",
            "freeCompilerArgs.add(\"-Xwarning-level=ERROR_SUPPRESSION:warning\")",
            "freeCompilerArgs.add(\"-Xdont-warn-on-error-suppression\")",
            "freeCompilerArgs.add(\"-Xsuppress-warning=ERROR_SUPPRESSION\")",
        )
        spellings.forEach { assertTrue(suppressesVisibility(it), it) }
        listOf("@Suppress(\"DEPRECATION\")", "@Suppress(\"MagicNumber\", \"CyclomaticComplexMethod\",)", "val invisible = true")
            .forEach { assertFalse(suppressesVisibility(it), it) }
    }

    /**
     * What the user did is a [io.github.johnnycube.poctos.domain.write.Confirmation], and only the design system's
     * confirmation sheet makes one, from the button the user held or the name the user typed. A feature passes it on; a
     * feature that built `Confirmation.Held()` itself would skip the hold.
     */
    @Test
    fun onlyTheConfirmationSheetOfTheDesignSystemMakesConfirmations() {
        val repository = module.canonicalFile.parentFile
        val makers = mainSources(repository, except = setOf("domain"))
            .filter { makesConfirmations(it.readText()) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .toSet()
        assertEquals(setOf("ui-kit/src/commonMain/kotlin/io/github/johnnycube/poctos/ui/write/WriteConfirmation.kt"), makers)
    }

    @Test
    fun theConfirmationScanCatchesEveryShape() {
        val shapes = mapOf(
            "qualified" to "fun a() = Confirmation.Held()",
            "backticks" to "fun a() = Confirmation.`Typed`(\"x\")",
            "reference" to "val make = Confirmation::Held",
            "import" to "import io.github.johnnycube.poctos.domain.write.Confirmation.Held",
            "import alias" to "import io.github.johnnycube.poctos.domain.write.Confirmation as Ok\nfun a() = Unit",
            "alias call" to "fun a() = Ok.Held()",
            "with" to "fun a() = with(Confirmation) { Held() }",
            "run" to "fun a() = Confirmation.run { Typed(\"x\") }",
            "template" to "fun a() = \"${'$'}{io.github.johnnycube.poctos.domain.write.Confirmation.Held()}\"",
        )
        shapes.forEach { (shape, text) -> assertTrue(makesConfirmations(text), shape) }
        assertEquals(false, makesConfirmations("/** Confirmation.Held() */\nfun a(c: Confirmation) = \"Held(\""))
    }

    /**
     * Outside `domain` no main source names the write port either: a feature that held a session's `writes` would
     * still need a ticket, which only the gate gets, but it has no business there. The gateway implements it
     * (`override val writes`), and `domain-testing`, which no release build reaches, fakes it.
     */
    @Test
    fun noOtherModuleReachesTheWritePort() {
        val repository = module.canonicalFile.parentFile
        val reaching = mainSources(repository, except = setOf("domain", "domain-testing"))
            .filter { WRITE_PORT.containsMatchIn(code(it.readText())) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .toList()
        assertTrue(mainSources(repository, except = emptySet()).count() > 100)
        assertEquals(emptyList(), reaching)
    }

    @Test
    fun thePortScanSeesInsideTemplatesAndBackticks() {
        assertTrue(WRITE_PORT.containsMatchIn(code("fun a(session: ClusterSession) = \"${'$'}{session.writes}\"")))
        assertTrue(WRITE_PORT.containsMatchIn(code("fun a(session: ClusterSession) = session.`writes`")))
        assertTrue(WRITE_PORT.containsMatchIn(code("fun a(writes: Any) = \"${'$'}writes\"")))
        assertEquals(false, WRITE_PORT.containsMatchIn(code("/** session.writes */ val text = \"no writes\"")))
    }

    /** Every shipped source of the repository ([ShippedSources]), but those of the top-level directories [except]. */
    private fun mainSources(repository: File, except: Set<String>, extensions: Set<String> = setOf("kt")): Sequence<File> =
        ShippedSources.files(repository, extensions)
            .filter { it.relativeTo(repository).invariantSeparatorsPath.substringBefore('/') !in except }

    private companion object {
        val SKIPPED_DIRECTORIES = ShippedSources.SKIPPED_DIRECTORIES

        /** A directory added to a source set, in any build file, the root's included. */
        val SOURCE_FOLDER = Regex("""\b(srcDirs?|setSrcDirs)\b""")

        /**
         * Sources added anywhere: a directory to a source set or a variant, sources to a compilation, a source set made
         * or made to depend on another, a set, build type or flavour named like a test, and a hand at a task's running
         * or at the check itself.
         */
        private val ADDS_SOURCES = Regex(
            listOf(
                """\b(srcDirs?|setSrcDirs|addStaticSourceDirectory|addGeneratedSourceDirectory|setSource)\b|\.\s*directories\b""",
                """\bsource\s*\(|\bsources\s*\.\s*from\b""",
                """\bby\s+(creating|registering)\b""",
                """\bsourceSets\s*\.\s*(create|register|maybeCreate)\b""",
                """\bsourceSets\b[\s\S]{0,80}?\.\s*(let|run|apply|also)\s*\{[^}]*\b(create|register|maybeCreate)\s*\(""",
                """\b\w*(Main|Test)\b(\s*\.\s*get\s*\(\s*\))?\s*\.\s*dependsOn\b|\bdependsOn\s*\([^)]*\b\w*(Main|Test)\b""",
                """\.\s*getByName\s*\([^)]*\)\s*\.\s*dependsOn\b|::\s*dependsOn\b""",
                """\b(create|register|maybeCreate)\s*(<[^>]*>)?\s*\(\s*"[^"]*[tT]est[^"]*"""",
                """\benabled\s*=|\bsetEnabled\b|\bonlyIf\b|\btaskGraph\b""",
                """(?i:check\W*source\W*folders)""",
            ).joinToString("|"),
        )

        /** Inside a `sourceSets { … }` block, nothing is made and nothing depends on anything. */
        private val IN_SOURCE_SETS = Regex("""\b(create|register|maybeCreate|creating|registering|dependsOn)\b""")

        /** The lines of a build file, without its comments, that add sources ([ADDS_SOURCES], [IN_SOURCE_SETS]). */
        fun addsSources(buildFile: String): List<String> {
            val text = KotlinSource.withoutComments(buildFile)
            val blocks = Regex("""\bsourceSets\s*\{""").findAll(text).map { opening ->
                var depth = 0
                var at = opening.range.last
                do {
                    when (text[at]) {
                        '{' -> depth++
                        '}' -> depth--
                    }
                    at++
                } while (depth > 0 && at < text.length)
                opening.range.last until at
            }.toList()
            val offsets = ADDS_SOURCES.findAll(text).map { it.range.first } +
                IN_SOURCE_SETS.findAll(text).map { it.range.first }.filter { at -> blocks.any { at in it } }
            return offsets.map { at -> text.substring(text.lastIndexOf('\n', at) + 1).substringBefore('\n').trim() }.distinct().toList()
        }

        /** The build files' own uses, each with its reason. */
        val ALLOWED_SOURCE_FOLDERS = setOf(
            // The minified build compiles the release code itself, src/release, which the scans read as any other set.
            "app-android/build.gradle.kts: sourceSets.getByName(\"minified\").kotlin.directories += \"src/release/kotlin\"",
            // Assets: the licence texts, copied into every APK. No code.
            "app-android/build.gradle.kts: variant.sources.assets?.addGeneratedSourceDirectory(copy, LicenceAssets::outputDir)",
            // The signing check refuses releaseApk once the task graph is known; it switches no task off.
            "app-android/build.gradle.kts: gradle.taskGraph.whenReady {",
        )

        /**
         * A window holder that opens a window in any form: a call with or without a receiver (`with(window) { open(…) }`)
         * or a reference. `sessions.open` opens a session.
         */
        val OPENS = Regex("""(?<!sessions\.)\bopen\s*\(|(?<!sessions)::\s*open\b""")

        /**
         * Reflection, which reaches what `internal` hides. As pock8s's rule, and stricter where poctos's names allow:
         * - a class by name; its methods, constructors, fields, nested classes or instance, by property, by getter, or
         *   bare as inside `with(type) { … }`; a new instance (`DocumentBuilderFactory`'s factory method is no
         *   reflection);
         * - access overrides, method handles, `Unsafe`, and the packages `java.lang.reflect`, `java.lang.invoke`,
         *   `kotlin.reflect` (all of it: `KClass` and `typeOf` too), `sun.misc` and `jdk.internal`;
         * - a class object kept or handled: `X::class` only as an argument or for its name, `X::class.java` only as an
         *   argument, never in `with(…)`, and no `javaClass` and no `.kotlin`. A `KClass`'s `members` would otherwise
         *   need its own rule, and `members` alone names poctos's cluster and etcd members;
         * - (R3-1, R3-2) a reflective getter by name, called or referenced, `::members` and its kin, `Class<…>` or
         *   `KClass<…>` as a type, and `ServiceLoader`.
         */
        val REFLECTION = Regex(
            listOf(
                """\bClass\s*(\.|::)\s*forName\b|::\s*forName\b|\bloadClass\b|\bServiceLoader\b""",
                """\bgetDeclared\w*|\bdeclared(Constructors?|Methods?|Fields?|Classes|Members|Functions)\b""",
                // R3-1, as pock8s: the getters with or without a call, references to the reflective members, and
                // `Class` or `KClass` as a type, which only reflection needs (none in main code today).
                """\bget(Declared)?(Methods?|Constructors?|Fields?|Classes|DeclaredClasses)\b""",
                """::\s*(methods|constructors|classes|nestedClasses|members|declared\w*)\b""",
                """\bK?Class\s*<|:\s*K?Class\b|\bas\??\s*K?Class\b""",
                """\b(methods|constructors|classes|nestedClasses|sealedSubclasses)\b|\.\s*(fields|objectInstance)\b""",
                """(?<!DocumentBuilderFactory\.)\bnewInstance\b""",
                """\b(isAccessible|setAccessible|trySetAccessible)\b""",
                """\bjava\.lang\.(reflect|invoke)\b|\bMethodHandles?\b""",
                """\bkotlin\.reflect\b|\bsun\.misc\b|\bjdk\.internal\b|\bUnsafe\b""",
                """\bjavaClass\b|(?<!\bimport\s[\w.]{0,200})\.\s*kotlin\b""",
                """::\s*class\b(?!\s*(\.\s*java\s*)?[,)](?!\s*\.)|\s*\.\s*(simpleName|qualifiedName)\b)""",
                """\bwith\s*\(\s*[\w.]*::\s*class\b""",
            ).joinToString("|"),
        )

        /** The session's write port by name; the gateway's `override val writes` declares it. */
        val WRITE_PORT = Regex("""(?<!val )\bwrites\b""")

        /** See [KotlinSource]: no comments, no string contents, but the code of string templates, and no backticks. */
        fun code(source: String): String = KotlinSource.code(source)

        /** In the root build file only, once: every Kotlin compilation fails on a suppressed error. */
        const val ERROR_SUPPRESSION_IS_AN_ERROR = "\"-Xwarning-level=ERROR_SUPPRESSION:error\""

        /** Flags that suppress the visibility errors, undo [ERROR_SUPPRESSION_IS_AN_ERROR] or open a module to another. */
        private val FORBIDDEN = Regex(
            """"INVISIBLE_[A-Z_]+"|-Xfriend-paths|friendPaths|-Xdont-warn-on-error-suppression|-Xsuppress-version-warnings""" +
                """|-Xwarning-level|ERROR_SUPPRESSION|-Xsuppress-warning""",
        )

        private val SUPPRESS = Regex("""@(\w+:)?(kotlin\.)?Suppress\s*\(""")

        private val SUPPRESS_ALIAS = Regex("""import\s+kotlin\.Suppress\s+as\s|typealias\s+\w+\s*=\s*(kotlin\.)?Suppress\b""")

        /** One warning's name as a plain literal: no concatenation, no constant, no template. */
        private val PLAIN_NAME = Regex("""\s*"[A-Za-z_]+"\s*""")

        fun suppressesVisibility(text: String): Boolean =
            FORBIDDEN.containsMatchIn(text) || SUPPRESS_ALIAS.containsMatchIn(text) ||
                SUPPRESS.findAll(text).any { annotation ->
                    val arguments = argumentsAfter(text, annotation.range.last + 1) ?: return@any true
                    arguments.split(',').filter { it.isNotBlank() }.any { !PLAIN_NAME.matches(it) || "INVISIBLE" in it }
                }

        /** The text between the opening parenthesis before [from] and its closing one, or null if it never closes. */
        private fun argumentsAfter(text: String, from: Int): String? {
            var depth = 1
            for (index in from until text.length) {
                when (text[index]) {
                    '(' -> depth++
                    ')' -> if (--depth == 0) return text.substring(from, index)
                }
            }
            return null
        }

        private val CONFIRMATION_MADE = Regex(
            """\bConfirmation\s*\.\s*(Held|Typed)\b|::\s*(Held|Typed)\b|import\s+[\w.]*\bConfirmation\s*\.|""" +
                """import\s+[\w.]*\bConfirmation\b[\w.]*\s+as\b|typealias\s+\w+\s*=\s*[\w.]*\bConfirmation\b|""" +
                """\b(Held|Typed)\s*\(""",
        )

        /**
         * Whether a source makes a confirmation: `Confirmation.Held`, a reference, an import of one or an alias of the
         * class, or a call of anything named `Held` or `Typed` (`Ok.Held()` after `import … as Ok`).
         */
        fun makesConfirmations(source: String): Boolean = CONFIRMATION_MADE.containsMatchIn(code(source))
    }
}
