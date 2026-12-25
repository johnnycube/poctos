import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

buildscript {
    dependencies {
        // Kover makes its HTML report with it. The version Kover asks for has known faults.
        constraints { classpath(libs.freemarker) }
    }
}

plugins {
    // Root lifecycle tasks, so `./gradlew build` also runs the checks of the build logic itself.
    base
    // Adds checkModuleDependencies to every module and runs it with `check`. See CONTRIBUTING.md, "Modules".
    id("poctos.module-dependencies")
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.metro) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.kover) apply false
}

allprojects {
    group = "io.github.johnnycube.poctos"
    version = "0.1.0-SNAPSHOT"
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
    dependsOn("ktlintCheck")
}

// ktlint runs from its Maven Central artifact (covered by gradle/verification-metadata.xml), not through a third-party
// Gradle plugin. The rules and their exceptions live in .editorconfig. `check`, and so `build`, runs ktlintCheck.
val ktlint: Configuration = configurations.create("ktlint") {
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}

dependencies {
    ktlint(libs.ktlint.cli)
}

val ktlintPatterns = listOf("**/src/**/*.kt", "*.kts", "*/*.kts", "!**/build/**")
val ktlintInputs = fileTree(rootDir) {
    include("**/src/**/*.kt", "*.kts", "*/*.kts", ".editorconfig")
    exclude("**/build/**")
}

val ktlintCheck = tasks.register<JavaExec>("ktlintCheck") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks the Kotlin sources and build scripts with ktlint."
    val report = layout.buildDirectory.file("reports/ktlint/ktlint.txt")
    inputs.files(ktlintInputs).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(report)
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    // ktlint embeds the IntelliJ PSI, which still uses sun.misc.Unsafe.
    jvmArgs("--sun-misc-unsafe-memory-access=allow")
    // The forked JVM's heap; without a limit it may take a quarter of the machine's memory.
    maxHeapSize = "1g"
    workingDir = rootDir
    // The plain reporter prints to the console; the second one writes the report that makes the task up to date.
    args(listOf("--relative", "--reporter=plain", "--reporter=plain,output=${report.get().asFile}") + ktlintPatterns)
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Fixes the ktlint findings that can be fixed automatically."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    // ktlint embeds the IntelliJ PSI, which still uses sun.misc.Unsafe.
    jvmArgs("--sun-misc-unsafe-memory-access=allow")
    // The forked JVM's heap; without a limit it may take a quarter of the machine's memory.
    maxHeapSize = "1g"
    workingDir = rootDir
    args(listOf("--relative", "--format") + ktlintPatterns)
}

// The percentage of its lines that the tests of a module have to run (`./gradlew koverVerify`, part of `check`): a little below
// what they ran on 20 December 2026. Raise one when the tests got better; lower none without a reason in the commit. The modules
// that decide about a write or send one come first; data-demo ends one, too. data-vault and app-android are Android's own code, which
// tests on the JVM reach in part; the instrumented tests on an emulator do not count here.
val coverage = mapOf(
    "domain" to 94,
    "data-talos-writes" to 96,
    "data-talos" to 89,
    "data-demo" to 95,
    "data-db" to 86,
    "data-vault" to 78,
    "navigation" to 95,
    "ui-kit" to 86,
    "feature-shell" to 95,
    "feature-clusters" to 93,
    "feature-machines" to 96,
    "feature-logs" to 95,
    "app-android" to 86,
)

subprojects {
    val bound = coverage[name] ?: return@subprojects
    apply(plugin = "org.jetbrains.kotlinx.kover")
    extensions.configure<KoverProjectExtension> {
        // The classes of the libraries run as they are: looking at them too costs every test seconds.
        currentProject.instrumentation.includedClasses.add("io.github.johnnycube.poctos.*")
        reports {
            // What Compose, SQLDelight and Metro generate is not what the tests are for.
            filters.excludes.classes("*.resources.*", "*ComposableSingletons*")
            total.verify.rule { minBound(bound) }
        }
    }
}

// detekt looks for faults, with the rules of config/detekt.yml. It runs as ktlint does, from its Maven Central artifact, once
// over the code that ships, with its classpath: most of its rules need the types. That takes a while, so `check` leaves it out;
// CI runs `./gradlew build detektCheck`. It is a task of app-android, whose release classpath holds every other module.
val detektCli = libs.detekt.cli
val detektGuava = libs.guava
// Their code ships; the fakes and the screenshot tools do not.
val shippedModules = subprojects.filter { it.name !in setOf("domain-testing", "ui-testing") }.map { it.projectDir }
project(":app-android") {
    val detekt: Configuration = configurations.create("detekt") {
        isCanBeConsumed = false
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
        }
    }
    dependencies {
        detekt(detektCli)
        // The versions detekt's Kotlin analysis asks for have known faults: guava is raised, and lz4 is not needed here.
        constraints { detekt(detektGuava) }
    }
    detekt.exclude(group = "org.lz4", module = "lz4-java")
    pluginManager.withPlugin("com.android.application") {
        val components = extensions.getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>()
        components.onVariants(components.selector().withName("release")) { variant ->
            tasks.register<JavaExec>("detektCheck") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description = "Looks for faults in the code that ships with detekt."
                // Of two actuals of one declaration only Android's: the other one is for the tests.
                val sources = files(
                    shippedModules.flatMap { folder ->
                        val sets = listOf("commonMain", "androidMain", "main", "release").map { folder.resolve("src/$it/kotlin") }
                        if (sets[1].isDirectory) sets else sets + folder.resolve("src/jvmMain/kotlin")
                    }.filter { it.isDirectory },
                )
                val config = rootProject.layout.projectDirectory.file("config/detekt.yml")
                val baseline = rootProject.layout.projectDirectory.file("config/detekt-baseline.xml")
                val report = layout.buildDirectory.file("reports/detekt/detekt.md")
                // Everything that ships, as the compiler reads it: Android strips from the jars it packs what names the top-level
                // functions in them.
                val apiUsage = objects.named<Usage>(Usage.JAVA_API)
                val forAndroid = objects.named<TargetJvmEnvironment>(TargetJvmEnvironment.ANDROID)
                val jars = variant.runtimeConfiguration.incoming.artifactView {
                    withVariantReselection()
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, apiUsage)
                        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, forAndroid)
                        attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar")
                    }
                }.files
                val libraries = files(jars, components.sdkComponents.bootClasspath)
                inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
                inputs.files(config, baseline).withPathSensitivity(PathSensitivity.NAME_ONLY)
                inputs.files(libraries).withNormalizer(ClasspathNormalizer::class.java)
                outputs.file(report)
                outputs.cacheIf { true }
                classpath = detekt
                mainClass.set("dev.detekt.cli.Main")
                // detekt embeds the Kotlin compiler, which still uses sun.misc.Unsafe.
                jvmArgs("--sun-misc-unsafe-memory-access=allow")
                maxHeapSize = "2g"
                workingDir = rootDir
                argumentProviders.add(
                    CommandLineArgumentProvider {
                        listOf("--input", sources.joinToString(":"), "--config", config.asFile.path, "--baseline", baseline.asFile.path) +
                            listOf("--analysis-mode", "full", "--classpath", libraries.asPath, "--jvm-target", "17") +
                            listOf("--base-path", rootDir.path, "--report", "markdown:${report.get().asFile}") +
                            // For the compiler: the common and the Android code are one module here.
                            listOf("--", "-Xmulti-platform")
                    },
                )
            }
        }
    }
}

// Suppressing a visibility error (INVISIBLE_REFERENCE and its kin) would let a module call another's internals, the
// write tickets included; the compiler only warns about such a suppression. Raised to an error in every Kotlin
// compilation, main and test, it also catches a name split over a concatenation or kept in a constant. It catches only
// the upper-case spelling: the compiler matches a suppressed name ignoring case, so a lower-case invisible_reference
// compiles, and the domain's WriteGateArchitectureTest refuses a name in any other spelling. A second warning level for
// the same diagnostic fails the compiler, and that test keeps this flag here and every other copy of it, or of a flag
// that undoes it, out of the repository. The same in pock8s and poctos.
//
// The write fence relies on this flag: a module without the library's writes artifact on its compile classpath
// cannot call a write, because the compiler's missing-class errors can then not be suppressed either (in upper case;
// another spelling is the domain test's, and the compiler's back end cannot generate a call to a missing class anyway,
// though it lets such a module hold a ticket typed as Any). A module that sets its compiler arguments instead of adding
// to them would drop it, so checkCompileClasspaths requires it in every compilation and refuses any argument it does
// not know.
val suppressionIsAnError = "-Xwarning-level=ERROR_SUPPRESSION:error"
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions.freeCompilerArgs.add(suppressionIsAnError)
    }
}

// The checks below judge what the build's model says (a compile task's sources, libraries and arguments, a
// compilation's source sets, a module's archive tasks), and they read that model on the build's own thread only. With
// org.gradle.parallel a task's inputs are evaluated on a worker that holds only its own module: a provider that reached
// into a compile task or a task container there raced with other modules' workers, which realise tasks in the same
// modules, and failed with ConcurrentModificationException, NoSuchElementException or a silently empty answer. So each
// such read is a ModelRead, taken once when the task graph is calculated (a check's dependsOn asks for it) or, at the
// latest, when the graph is ready, before any task runs, and only if a task that uses it is in the graph. At execution
// time a check only evaluates what was taken: file collections, which Gradle evaluates as any task's inputs, lists of
// strings and the module's own configurations. Nothing can change the model in between: no build file but this one
// reaches the task graph or a task's actions (WriteGateArchitectureTest, noBuildFileAddsASourceFolder).
class ModelRead<T : Any>(private val users: List<String>, private val read: () -> T) {
    private val value = java.util.concurrent.atomic.AtomicReference<T>()

    /** The value, read now if it was not yet; on the build's own thread only. */
    fun take(): T = value.get() ?: read().also { value.set(it) }

    /** At the end of configuration: the value, if a task of [users] runs in this build. */
    fun takeFor(graph: TaskExecutionGraph) {
        if (users.any { graph.hasTask(it) }) take()
    }

    /** At execution time: the value taken, never a read of the model. */
    fun taken(): T =
        value.get() ?: throw GradleException("The build's model was not read before the tasks ran: the root build file's wiring is broken")
}
val modelReads = mutableListOf<ModelRead<*>>()
fun <T : Any> modelRead(users: List<String>, read: () -> T): ModelRead<T> = ModelRead(users, read).also { modelReads += it }
gradle.taskGraph.whenReady {
    val graph = this
    // By index: a read may realise a task whose configuration adds another read.
    var next = 0
    while (next < modelReads.size) modelReads[next++].takeFor(graph)
}

// Every library and module that a build file declares for main code has to be named by a class of that module, as Android
// compiles it, or for the JVM where a module has no Android target. The classes decide, so what only generated code, the manifest
// or a service loader needs is listed here, with the reason.
val unusedButNeeded = mapOf(
    // Dispatchers.Main finds Android's main thread through it.
    "data-vault" to setOf("org.jetbrains.kotlinx:kotlinx-coroutines-android"),
    "app-android" to setOf(
        "org.jetbrains.kotlinx:kotlinx-coroutines-android",
        // CameraX loads it by the name in its own manifest.
        "androidx.camera:camera-camera2",
    ),
    // Skia's native library, for the screenshots.
    "ui-testing" to setOf("org.jetbrains.compose.desktop:desktop-jvm-*"),
)
subprojects {
    val module = this
    val unused = tasks.register<io.github.johnnycube.poctos.buildlogic.CheckUnusedDependencies>("checkUnusedDependencies") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails if the main code of this module uses nothing of a library or module it declares."
        accepted.set(unusedButNeeded[module.name].orEmpty())
        report.set(layout.buildDirectory.file("reports/unused-dependencies.txt"))
    }
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(unused) }
    fun reads(compilation: org.jetbrains.kotlin.gradle.plugin.KotlinCompilation<*>) {
        val android = compilation.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.androidJvm
        val taken = modelRead(listOf("$path:checkUnusedDependencies")) {
            val libraries = (compilation.compileTaskProvider.get() as org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool).libraries
            // The Android plugin compiles the app's Kotlin itself, and the compilation then knows no folder of its classes.
            val classes =
                files(
                    compilation.compileTaskProvider.flatMap {
                        (it as org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile).destinationDirectory
                    },
                )
            Triple(configurations.getByName(compilation.compileDependencyConfigurationName), libraries, classes)
        }
        unused.configure {
            compiled.from(provider { taken.take().third })
            classpath.from(provider { taken.take().second })
            declared.set(provider { io.github.johnnycube.poctos.buildlogic.DependencyUse.declared(taken.taken().first, android) })
            names.set(declared.map { it.keys })
            nameless.set(provider { io.github.johnnycube.poctos.buildlogic.DependencyUse.nameless(taken.taken().first) })
        }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        afterEvaluate {
            val targets = extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension>().targets
            val jvm = targets.filter { it.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.jvm }
            val android = targets.filter { it.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.androidJvm }
            reads(android.ifEmpty { jvm }.single().compilations.getByName("main"))
        }
    }
    pluginManager.withPlugin("com.android.application") {
        afterEvaluate {
            reads(
                extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension>().target.compilations.getByName(
                    "release",
                ),
            )
        }
    }
}

// Golden screenshots are inputs of the tests that compare against them (ui-testing's ScreenshotMatrix): a changed or
// deleted golden reruns the comparison instead of reusing a cached pass.
subprojects {
    pluginManager.withPlugin("io.github.takahirom.roborazzi") {
        tasks.withType<Test>().configureEach {
            inputs.files(fileTree("screenshots")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("screenshotGoldens")
        }
    }
}

// Where main code comes from: the architecture tests scan every Kotlin file outside the build output and the test
// source sets (ShippedSources in domain-testing), so no main compilation may read from elsewhere. checkSourceFolders
// (build-logic, SourceFolders.kt) runs with check in every module and judges every file each main compilation reads:
// its source sets' folders, the files its compile tasks compile (so `source(...)` on a compile task shows up as well),
// and an Android module's variants' Kotlin and Java folders and compilers. A test-named folder made a dependency of a
// main set, or added through the variant API, fails it. The same in pock8s and poctos.
//
// Tamper-evident: every check gets this build's id, new in every build and kept in this script only (never in
// `extra`), and writes it into its report with the fingerprint of the files it judged, then OK. The domain's
// SourceFolderReportsTest runs after every check, in a task of its own, with the same id, the list of every module and this
// script's own copy of what each module compiles. It fails unless every module's report is of this build, has the
// fingerprint of the files the test collected itself and says OK; it also judges those files itself. A check switched
// off, skipped, left out, fed another map or replaced cannot pass unseen. Build scripts are trusted code, and this file
// is reviewed by hand.
val thisBuild = java.util.UUID.randomUUID().toString()
val kotlinOrAndroid = listOf(
    "org.jetbrains.kotlin.multiplatform",
    "org.jetbrains.kotlin.jvm",
    "org.jetbrains.kotlin.android",
    "com.android.application",
    "com.android.library",
    "com.android.kotlin.multiplatform.library",
)
// What the main compilations of each module that compiles code read, by module folder and reader: the same providers
// the module's check gets, held here, where no module reaches them.
val compiledBy = sortedMapOf<String, MutableMap<String, Provider<List<String>>>>()
subprojects {
    val module = projectDir.relativeTo(rootDir).invariantSeparatorsPath
    val readers = sortedMapOf<String, Provider<List<String>>>()
    val sourceFolders = tasks.register<io.github.johnnycube.poctos.buildlogic.CheckSourceFolders>("checkSourceFolders") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails if a main compilation reads code from a folder the architecture tests do not scan."
        buildId.set(thisBuild)
        moduleDirectory.set(projectDir.absolutePath)
        compilesCode.convention(false)
        report.set(layout.buildDirectory.file("reports/source-folders.txt"))
    }
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(sourceFolders) }
    kotlinOrAndroid.forEach { id ->
        pluginManager.withPlugin(id) {
            compiledBy[module] = readers
            sourceFolders.configure { compilesCode.set(true) }
        }
    }
    // The check runs after the tasks that make what it reads (Compose resources, SQLDelight), or it would judge a
    // folder before its generated code is there and its fingerprint would differ from the test's.
    fun reads(reader: String, paths: Provider<List<String>>, madeBy: Any) {
        readers[reader] = paths
        sourceFolders.configure {
            read.put(reader, paths)
            dependsOn(madeBy)
        }
    }
    fun files(vararg collections: FileCollection?): List<String> =
        collections.filterNotNull().flatMap { it.files }.map { it.absolutePath }.sorted()
    // What the module's check and the domain's test read from the model: the file collections, taken on the build's
    // thread; their files are listed when the check runs, after the tasks that make them.
    val readUsers = listOf("$path:checkSourceFolders", ":domain:checkSourceFolderReports")
    fun readsModel(reader: String, collections: ModelRead<out List<FileCollection>>) =
        reads(reader, provider { files(*collections.taken().toTypedArray()) }, provider { collections.take() })
    fun readMain(target: org.jetbrains.kotlin.gradle.plugin.KotlinTarget, javaTask: String? = null) {
        // kotlin("jvm")'s one target has no name.
        val name = target.name.ifEmpty { "jvm" }
        target.compilations.matching { it.name == "main" }.configureEach {
            val compilation = this
            val sets = modelRead(readUsers) { compilation.allKotlinSourceSets.map { it.kotlin.sourceDirectories } }
            readsModel("$name main, its source sets", sets)
            // Not the task provider's map, which would make the check wait for the compiler: only for what makes its sources.
            val kotlinSources = modelRead(readUsers) {
                listOf((compilation.compileTaskProvider.get() as org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool).sources)
            }
            readsModel("$name main, its Kotlin compiler", kotlinSources)
            val jvm = compilation as? org.jetbrains.kotlin.gradle.plugin.mpp.KotlinJvmCompilation
            if (javaTask != null || jvm != null) {
                val javaSources = modelRead(readUsers) {
                    val compile = javaTask?.let { tasks.findByName(it) as? JavaCompile } ?: jvm?.compileJavaTaskProvider?.get()
                    listOfNotNull(compile?.source)
                }
                readsModel("$name main, its Java compiler", javaSources)
            }
        }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension>().targets.configureEach { readMain(this) }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        readMain(extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>().target, javaTask = "compileJava")
    }
    fun readVariant(name: String, sources: com.android.build.api.variant.Sources, compiled: Boolean) {
        listOfNotNull(sources.kotlin?.let { "Kotlin" to it }, sources.java?.let { "Java" to it }).forEach { (language, folders) ->
            val paths = folders.all.map { all -> all.map { it.asFile.absolutePath }.sorted() }
            reads("variant $name, its $language folders", paths, project.files(folders.all))
        }
        if (!compiled) return
        val capital = name.replaceFirstChar { it.uppercase() }
        val compilerSources = modelRead(readUsers) {
            val names = setOf("compile${capital}Kotlin", "compile${capital}JavaWithJavac")
            val compile = tasks.matching { it.name in names }.toList()
            check(compile.isNotEmpty()) { "no compile task found for variant $name: the wiring in the root build file is broken" }
            compile.mapNotNull { task ->
                when (task) {
                    is org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool -> task.sources
                    is JavaCompile -> task.source
                    else -> null
                }
            }
        }
        readsModel("variant $name, its compilers", compilerSources)
    }
    pluginManager.withPlugin("com.android.application") {
        extensions.getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources, compiled = true) }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.getByType<com.android.build.api.variant.LibraryAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources, compiled = true) }
    }
    // A Kotlin Multiplatform library's Android code is compiled by its KMP target's compilation, read above.
    pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
        extensions.getByType<com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources, compiled = false) }
    }
}

// SourceFolderReportsTest reads every module's report of this build, so it runs after all checks, with the domain's check. It
// leaves the domain's jvmTest, a fast loop that needs no other module, for a task of its own. It gets the id, the folder of
// every module (a module with a Groovy or renamed build file included), and per module that compiles code the folders and
// files its main compilations read, from the providers above: never what a check was fed. The id changes every build, so the
// test never comes from a cache.
val modules = subprojects.map { it.projectDir.relativeTo(rootDir).invariantSeparatorsPath }.sorted()
val checks = subprojects.map { "${it.path}:checkSourceFolders" }
project(":domain") {
    tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
        filter { excludeTestsMatching("*.SourceFolderReportsTest") }
    }
    val reports = tasks.register<Test>("checkSourceFolderReports") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails unless every module's source folders were checked in this build and passed."
        val jvmTest = tasks.named<Test>("jvmTest")
        testClassesDirs = files(jvmTest.map { it.testClassesDirs })
        classpath = files(jvmTest.map { it.classpath })
        useJUnit()
        filter { includeTestsMatching("*.SourceFolderReportsTest") }
        dependsOn(checks)
        inputs.property("buildId", thisBuild)
        jvmArgumentProviders.add(
            CommandLineArgumentProvider {
                listOf("-Dpoctos.buildId=$thisBuild", "-Dpoctos.modules=${modules.joinToString(",")}") +
                    compiledBy.map { (module, readers) ->
                        // Only the outermost of nested paths: walking a folder finds the files under it again.
                        val roots = readers.values.flatMap { it.get() }.distinct().sorted()
                        val outermost = roots.filter { path -> roots.none { path.startsWith("$it/") } }
                        "-Dpoctos.compiled.$module=${outermost.joinToString(File.pathSeparator)}"
                    }
            },
        )
    }
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(reports) }
}

// The write fence (spec, "The write fence"). Only the write channel, data-talos-writes, may have talos-kmp's writes artifact on a
// compile classpath and enable its marker; without the artifact no source can call a write, and the flag above keeps
// the compiler's errors about it from being suppressed.
// The same in pock8s and poctos.
//
// - checkCompileClasspaths (build-logic, CompileClasspaths.kt) in every module, part of check, judges what each Kotlin
//   compilation, main and test, really compiles against: the resolved graph of its compile classpath and the files its
//   compile task hands the compiler. The writes artifact, by module identity also when an included build provides it,
//   and the write marker belong to the channel alone; a main compilation reads from the repository only other modules'
//   main output (compiled test classes never) and never gets the test fixtures' marker. It runs after the classpaths it
//   judges are built.
// - The gateways build for the JVM alone, which Android consumes: the classpath fence does not hold on Kotlin/Native.
//   Any other target in data-talos or data-talos-writes fails the build here, at configuration.
// - checkWriteFence (build-logic, WriteFence.kt) in the gateways is the canary: it compiles the snippets in
//   build-logic/src/main/resources/writeFence/<module> with the catalog's Kotlin compiler against the module's own
//   classpath and arguments and requires the errors each snippet expects. A task of its own with its own heap.
// - The test fixtures' marker goes to the test compilations alone, decided by the compilation's own name, not by a task
//   name: `test`, `hostTest`, `debugUnitTest`, `debugAndroidTest`. Every other compilation is judged as main.
// - Confirmations: the domain marks the constructors of every `Confirmation` with an
//   internal marker, which ui-kit's build file enables for the confirmation sheet and this file for the test
//   compilations, by the compilations' own names. checkCompileClasspaths refuses it in a main compilation of any other
//   module, and the canary checkConfirmationFence compiles the forgeries in feature-machines, the feature that passes
//   confirmations on, and their twins in ui-kit, which must compile.
//
// Each report carries this build's id; the domain's WriteFenceReportsTest, in a task of its own that runs after every
// one of them, fails unless every module's reports are of this build, judged the compilations listed here and say OK.
val fenceWriteMarker = "io.github.johnnycube.taloskmp.writes.TalosWriteApi"
val fenceFixtureMarker = "io.github.johnnycube.poctos.domain.testing.WriteAuthorityFixture"
// The domain's marker on the constructors of a confirmation: ui-kit's build file enables it for the
// confirmation sheet, and the test compilations get it here, so tests make the confirmations they send.
val fenceConfirmationMarker = "io.github.johnnycube.poctos.domain.write.ConfirmationMaker"
val fenceConfirmationModule = "ui-kit"
// The canaries of the confirmation fence: a feature whose snippets must fail, and ui-kit, whose twins must compile.
val confirmationCanaries = listOf("feature-machines", fenceConfirmationModule)
val fenceWritesModule = "data-talos-writes"
// The library's writes package, which checkCompileClasspaths looks for in every jar and class folder a compiler gets.
val fenceWritesPackage = fenceWriteMarker.substringBeforeLast('.')
// Every module's main output, the class folders of its compilations that are not tests, for checkCompileClasspaths.
// And every target's api and runtime elements that are not a test's: the only variants a main compilation may resolve
// from a project.
val fenceMainVariants = mutableSetOf<String>()
val fenceMainOutputs = sortedMapOf<String, MutableList<FileCollection>>()
// The archives each module's main targets pack from that output: a target's own artifact task (`jvmJar`) and an Android
// AAR bundle not named like a test. A project's resolved artifact explains a file only as one of these or a main output.
val fenceMainArchives = sortedMapOf<String, () -> List<File>>()

// All three as one module reads them, by module: taken on the build's thread when the graph is ready, as plain paths,
// because a check reads every module's and must not reach into another module's tasks while tasks run. Reading them
// realises every module's main compile and archive tasks there, so each path is the one the build uses.
class FenceMain(val outputs: Map<String, List<String>>, val archives: Map<String, List<String>>, val variants: Set<String>)
val fenceMain = modelRead(subprojects.map { "${it.path}:checkCompileClasspaths" }) {
    FenceMain(
        outputs = fenceMainOutputs.mapValues { (_, outputs) -> outputs.flatMap { it.files }.map { it.absolutePath }.sorted() },
        archives = fenceMainArchives.mapValues { (_, archives) -> archives().map { it.absolutePath }.sorted() },
        variants = fenceMainVariants.toSortedSet(),
    )
}
// The catalog's Kotlin version, read here: inside `subprojects` the catalog accessor would look in the module.
val fenceKotlin = libs.versions.kotlin
// The folders whose libraries need no other explanation on a compiler's path: the Android SDK's platforms and build tools
// (only android.jar and the lambda stubs; CompileClasspathRules.isPlatformFile). Gradle's caches are not among them: a file
// there is explained only as a resolved artifact, or what a transform made of one.
val fencePlatformRoots = run {
    val local = rootDir.resolve("local.properties").takeIf { it.isFile }
        ?.let { file -> java.util.Properties().apply { file.reader().use(::load) }.getProperty("sdk.dir") }
    val sdk = (local ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT"))?.let(::File)
    listOfNotNull(sdk?.resolve("platforms"), sdk?.resolve("build-tools"))
}.map { it.absolutePath }
val moduleFolders = subprojects.associate { it.name to it.projectDir.absolutePath }
val fenceCompilations = sortedMapOf<String, MutableList<String>>()
val fenceChecks = mutableListOf<String>()
val gatewayModules = subprojects.filter {
    io.github.johnnycube.poctos.buildlogic.ModuleKind.of(it.name) in
        io.github.johnnycube.poctos.buildlogic.ModuleKind.GATEWAYS
}.map { it.name }.sorted()
subprojects {
    val module = this
    val kind = io.github.johnnycube.poctos.buildlogic.ModuleKind.of(name)
    val compilationNames = fenceCompilations.getOrPut(name) { mutableListOf() }
    // The artifact tasks of the module's targets that are not tests: what packs a main output into a jar.
    val mainArchiveTasks = mutableSetOf<String>()
    fun eachTarget(action: (org.jetbrains.kotlin.gradle.plugin.KotlinTarget) -> Unit) {
        pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension>().targets.configureEach { action(this) }
        }
        afterEvaluate {
            (extensions.findByName("kotlin") as? org.jetbrains.kotlin.gradle.dsl.KotlinSingleTargetExtension<*>)?.let { action(it.target) }
        }
    }
    eachTarget { target ->
        io.github.johnnycube.poctos.buildlogic.GatewayTargetRules.violation(path, kind, target.name, target.platformType.name)
            ?.let { throw GradleException(it) }
        if (!io.github.johnnycube.poctos.buildlogic.CompileClasspathRules.isTestNamed(target.name)) {
            fenceMainVariants += listOf(target.apiElementsConfigurationName, target.runtimeElementsConfigurationName)
            mainArchiveTasks += target.artifactsTaskName
        }
    }
    // A compilation is a test compilation by its own name, as a source set is (`test`, `hostTest`, `debugUnitTest`,
    // `debugAndroidTest`); every other one, a variant, a shared set's metadata or the desktop's `dev`, is judged as main.
    fun isTest(compilation: org.jetbrains.kotlin.gradle.plugin.KotlinCompilation<*>): Boolean =
        io.github.johnnycube.poctos.buildlogic.CompileClasspathRules.isTestNamed(compilation.name)

    // A compilation's compiler arguments, every marker it enables spelled as a flag, from its task and its source sets,
    // and the typed option that silences warnings as the flag it stands for.
    fun argumentsOf(
        compilation: org.jetbrains.kotlin.gradle.plugin.KotlinCompilation<*>,
    ): List<String> = compilation.compileTaskProvider.get().compilerOptions.let { options ->
        val silenced = listOfNotNull("-nowarn".takeIf { options.suppressWarnings.get() })
        val optIns = options.optIn.get() + compilation.allKotlinSourceSets.flatMap { it.languageSettings.optInAnnotationsInUse }
        silenced + options.freeCompilerArgs.get() + optIns.map { "-opt-in=$it" }
    }
    val ownMainOutputs = fenceMainOutputs.getOrPut(name) { mutableListOf() }
    fenceMainArchives[name] = {
        tasks.withType<org.gradle.api.tasks.bundling.AbstractArchiveTask>()
            .filter {
                it.name in mainArchiveTasks ||
                    (
                        Regex("bundle\\w*Aar").matches(it.name) &&
                            !io.github.johnnycube.poctos.buildlogic.CompileClasspathRules.isTestNamed(it.name)
                        )
            }
            .map { it.archiveFile.get().asFile }
    }
    val classpaths = tasks.register<io.github.johnnycube.poctos.buildlogic.CheckCompileClasspaths>("checkCompileClasspaths") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails if a compilation resolves the writes artifact outside the write channel, or a main one compiles test output."
        buildId.set(thisBuild)
        moduleName.set(module.name)
        repository.set(rootDir.absolutePath)
        modules.set(moduleFolders)
        writesModule.set(fenceWritesModule)
        writeMarker.set(fenceWriteMarker)
        writesPackage.set(fenceWritesPackage)
        fixtureMarker.set(fenceFixtureMarker)
        confirmationMarker.set(fenceConfirmationMarker)
        confirmationModule.set(fenceConfirmationModule)
        suppressionFlag.set(suppressionIsAnError)
        mainOutputs.set(provider { fenceMain.taken().outputs })
        mainArchives.set(provider { fenceMain.taken().archives })
        platformRoots.set(fencePlatformRoots)
        mainVariants.set(provider { fenceMain.taken().variants })
        report.set(layout.buildDirectory.file("reports/compile-classpaths.txt"))
    }
    fenceChecks += "$path:checkCompileClasspaths"
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(classpaths) }
    eachTarget { target ->
        target.compilations.configureEach {
            val compilation = this
            val label = "${target.name.ifEmpty { target.platformType.name }}/${compilation.name}"
            compilationNames += label
            val compileTask = compilation.compileTaskProvider
            compileTask.configure {
                val testOptIns = listOf("-opt-in=$fenceFixtureMarker", "-opt-in=$fenceConfirmationMarker")
                if (isTest(compilation)) compilerOptions.freeCompilerArgs.addAll(testOptIns)
            }
            if (!isTest(compilation)) ownMainOutputs += compilation.output.classesDirs
            val configuration = configurations.named(compilation.compileDependencyConfigurationName)
            val libraries = compileTask.map { (it as org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool).libraries }
            val main = !isTest(compilation)
            val android = compilation.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.androidJvm
            // The compilation's configuration, the files its compile task hands the compiler and its arguments, taken on the
            // build's thread; the check resolves the configuration and lists the files when it runs.
            val taken = modelRead(listOf("$path:checkCompileClasspaths")) {
                Triple(configuration.get(), libraries.get(), argumentsOf(compilation))
            }
            classpaths.configure {
                dependsOn(libraries)
                compilations.add(
                    provider {
                        val (resolved, libraryFiles, arguments) = taken.taken()
                        val incoming = resolved.incoming
                        val graph = incoming.resolutionResult.allComponents.filterNot { component ->
                            val id = component.id
                            id is org.gradle.api.artifacts.component.ProjectComponentIdentifier && id.build.buildPath == ":" &&
                                id.projectPath == module.path
                        }.map { component ->
                            val id = component.id as? org.gradle.api.artifacts.component.ProjectComponentIdentifier
                            io.github.johnnycube.poctos.buildlogic.ResolvedModule(
                                coordinates = component.moduleVersion?.let { "${it.group}:${it.name}" }.orEmpty(),
                                build = id?.build?.buildPath,
                                project = id?.projectPath,
                                variants = component.variants.map { it.displayName },
                                capabilities = component.variants.flatMap { variant ->
                                    variant.capabilities.map { "${it.group}:${it.name}" }
                                },
                                requested = component.dependents.map { it.requested.displayName }.distinct().sorted(),
                            )
                        }
                        // What each resolved file is the artifact of; a file dependency has no component. Android compiles
                        // against what Gradle's transforms made of the artifacts (the classes view), so that view counts too.
                        val classes = org.gradle.api.attributes.Attribute.of("artifactType", String::class.java)
                        val views = listOfNotNull(
                            incoming.artifactView { isLenient = true },
                            incoming.artifactView {
                                isLenient = true
                                attributes { attribute(classes, "android-classes-jar") }
                            }.takeIf { android },
                        )
                        val artifacts = views.flatMap { it.artifacts.artifacts }.map { artifact ->
                            val id = artifact.id.componentIdentifier
                            val project = id as? org.gradle.api.artifacts.component.ProjectComponentIdentifier
                            io.github.johnnycube.poctos.buildlogic.ResolvedArtifact(
                                file = artifact.file.absolutePath,
                                component = when (id) {
                                    is org.gradle.api.artifacts.component.ModuleComponentIdentifier -> "${id.group}:${id.module}"
                                    is org.gradle.api.artifacts.component.ProjectComponentIdentifier ->
                                        "${id.build.buildPath} ${id.projectPath}"
                                    else -> ""
                                },
                                build = project?.build?.buildPath,
                                project = project?.projectPath,
                                variant = artifact.variant.displayName,
                            )
                        }
                        io.github.johnnycube.poctos.buildlogic.CompilationClasspath(
                            name = label,
                            main = main,
                            modules = graph,
                            files = libraryFiles.files.map { it.absolutePath }.sorted(),
                            arguments = arguments,
                            artifacts = artifacts,
                        )
                    },
                )
            }
        }
    }
    // A canary: the catalog's compiler against the module's own main view, on the snippets of [corpus] for this module.
    // The gateways run the write fence's; feature-machines and ui-kit the confirmation fence's.
    fun canary(taskName: String, corpus: String, reportName: String, fence: String, failing: Boolean) {
        val fenceCompiler = configurations.create("${corpus}Compiler") {
            isCanBeConsumed = false
        }
        dependencies.add(fenceCompiler.name, "org.jetbrains.kotlin:kotlin-compiler-embeddable:${fenceKotlin.get()}")
        val canary = tasks.register<io.github.johnnycube.poctos.buildlogic.CheckWriteFence>(taskName) {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Compiles the $fence's snippets with the build's Kotlin compiler and checks every error it reports."
            title.set(fence)
            mustFail.set(failing)
            compiler.from(fenceCompiler)
            buildId.set(thisBuild)
            catalogVersion.set(fenceKotlin)
            pluginVersion.set(provider { getKotlinPluginVersion() })
            snippets.from(fileTree(rootDir.resolve("build-logic/src/main/resources/$corpus/${module.name}")) { include("*.snippet") })
            workDirectory.set(layout.buildDirectory.dir(reportName))
            report.set(layout.buildDirectory.file("reports/$reportName.txt"))
        }
        fenceChecks += "$path:$taskName"
        tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(canary) }
        eachTarget { target ->
            if (target.platformType == org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.jvm) {
                val main = target.compilations.getByName(org.jetbrains.kotlin.gradle.plugin.KotlinCompilation.MAIN_COMPILATION_NAME)
                // Taken on the build's thread, as the classpath check's arguments.
                val arguments = modelRead(listOf("$path:$taskName")) {
                    val task = main.compileTaskProvider.get() as org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
                    val options = task.compilerOptions
                    // What else decides how the compiler reads the snippets: the module's name (internal visibility),
                    // its language and API version. The gateway applies no compiler plugin; the write channel applies Metro,
                    // which only generates the channel's factory, and feature-machines and ui-kit apply Compose's, which
                    // only rewrites composable functions: the snippets have none, so they compile the same without them.
                    listOf("-jvm-target", options.jvmTarget.get().target) +
                        listOfNotNull(options.moduleName.orNull).flatMap { listOf("-module-name", it) } +
                        listOfNotNull(options.languageVersion.orNull).flatMap { listOf("-language-version", it.version) } +
                        listOfNotNull(options.apiVersion.orNull).flatMap { listOf("-api-version", it.version) } +
                        argumentsOf(main)
                }
                canary.configure {
                    moduleClasspath.from(main.compileDependencyFiles, main.output.classesDirs)
                    compilerArguments.set(provider { arguments.taken() })
                }
            }
        }
    }
    if (kind in io.github.johnnycube.poctos.buildlogic.ModuleKind.GATEWAYS) {
        canary("checkWriteFence", "writeFence", "write-fence", "write fence", failing = name != fenceWritesModule)
    }
    if (name in confirmationCanaries) {
        val failing = name != fenceConfirmationModule
        canary("checkConfirmationFence", "confirmationFence", "confirmation-fence", "confirmation fence", failing)
    }
}

// WriteFenceReportsTest leaves the domain's jvmTest, which stays a fast loop, for a task of its own: it runs after every
// module's checkCompileClasspaths, every gateway's checkWriteFence and every checkConfirmationFence, and with the
// domain's check.
project(":domain") {
    tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
        filter { excludeTestsMatching("*.WriteFenceReportsTest") }
    }
    val reports = tasks.register<Test>("checkWriteFenceReports") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails unless every module's write fence checks ran in this build and passed."
        val jvmTest = tasks.named<Test>("jvmTest")
        testClassesDirs = files(jvmTest.map { it.testClassesDirs })
        classpath = files(jvmTest.map { it.classpath })
        useJUnit()
        filter { includeTestsMatching("*.WriteFenceReportsTest") }
        dependsOn(fenceChecks)
        inputs.property("buildId", thisBuild)
        jvmArgumentProviders.add(
            CommandLineArgumentProvider {
                listOf(
                    "-Dpoctos.fence.buildId=$thisBuild",
                    "-Dpoctos.fence.modules=${moduleFolders.keys.sorted().joinToString(",")}",
                    "-Dpoctos.fence.gateways=${gatewayModules.joinToString(",")}",
                    "-Dpoctos.fence.confirmationCanaries=${confirmationCanaries.sorted().joinToString(",")}",
                ) + fenceCompilations.map { (name, labels) -> "-Dpoctos.fence.compilations.$name=${labels.sorted().joinToString(",")}" }
            },
        )
    }
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(reports) }
}

// The tests that read files outside their module declare those files as inputs: with the
// build cache on, a test whose inputs did not change comes from the cache, so a change only in what it reads would
// otherwise pass on an old result. The write-safety scans, and the guard of the live tests, read the repository as
// ShippedSources does: every file outside each build's output, the caches, the tooling folders and the notes. The
// licence tests read the licence folders, the NOTICE and LICENSE.
val buildOutputs = (allprojects.map { it.projectDir } + rootDir.resolve("build-logic"))
    .map { dir -> (dir.relativeTo(rootDir).invariantSeparatorsPath + "/build/**").removePrefix("/") }
val repositoryFiles = fileTree(rootDir) {
    exclude(buildOutputs)
    exclude("**/.gradle/**", "**/.git/**", "**/.kotlin/**", "**/.idea/**", "**/node_modules/**", ".notes/**")
}
val licenceFiles = files("NOTICE", "LICENSE", "ui-kit/licenses", "app-android/licenses")
// The About text stands in the app and on the website, its warning and its line that poctos is unofficial also in the
// README, and that poctos is provided as is also in SECURITY.md and on two more pages; AboutTextTest of feature-shell
// compares them.
val aboutTextFiles = files(
    "README.md",
    "SECURITY.md",
    "site/hugo.yaml",
    "site/content/about.md",
    "site/content/licences.md",
    "site/content/security.md",
    "site/layouts/home.html",
    "site/layouts/_partials/custom/footer.html",
)
val repositoryReaders = mapOf(
    ":domain" to setOf("jvmTest", "checkSourceFolderReports", "checkWriteFenceReports"),
    ":data-talos" to setOf("jvmTest"),
    ":data-talos-writes" to setOf("jvmTest"),
)
// A null task name: every test task of the module.
val licenceReaders = mapOf<String, String?>(
    ":feature-shell" to "desktopTest",
    ":app-android" to null,
)
repositoryReaders.forEach { (path, names) ->
    project(path) {
        tasks.withType<Test>().matching { it.name in names }.configureEach {
            inputs.files(repositoryFiles).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("repositoryFiles")
            // The write channel's ABI dump is part of what they read: `./gradlew updateKotlinAbi build` writes it first.
            mustRunAfter(":$fenceWritesModule:updateKotlinAbi")
        }
    }
}
// The Kotlin plugin does not order its own check after its update: in `./gradlew updateKotlinAbi build` Gradle rejects
// the check for reading the dump the update writes, unless the update comes first.
project(":$fenceWritesModule") {
    tasks.matching { it.name == "checkKotlinAbi" }.configureEach { mustRunAfter("updateKotlinAbi") }
}
// The app's unit tests read the Kotlin files of every module (AndroidRegexArchitectureTest: every regex of the main code
// reads the same on Android's engine; KeyboardPrivacyProvidersTest: no module but the app provides the keyboard privacy;
// WebLinkArchitectureTest: no other way to the web, Java files too);
// only those, so a change in docs or the site leaves their results in the cache.
val kotlinFiles = repositoryFiles.matching { include("**/*.kt", "**/*.java") }
val kotlinReaders = mapOf<String, String?>(
    ":app-android" to null,
)
kotlinReaders.forEach { (path, name) ->
    project(path) {
        tasks.withType<Test>().matching { name == null || it.name == name }.configureEach {
            inputs.files(kotlinFiles).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("kotlinFiles")
        }
    }
}
licenceReaders.forEach { (path, name) ->
    project(path) {
        tasks.withType<Test>().matching { name == null || it.name == name }.configureEach {
            inputs.files(licenceFiles).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("licenceFiles")
        }
    }
}
project(":feature-shell") {
    tasks.withType<Test>().matching { it.name == "desktopTest" }.configureEach {
        inputs.files(aboutTextFiles).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("aboutTextFiles")
    }
}
// KeyboardGuideTest compares the guide's table of keys with the app's list.
project(":ui-kit") {
    tasks.withType<Test>().matching { it.name == "desktopTest" }.configureEach {
        inputs.file(rootProject.file("site/content/docs/keyboard.md"))
            .withPathSensitivity(PathSensitivity.RELATIVE)
            .withPropertyName("keyboardGuide")
    }
}
