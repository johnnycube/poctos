plugins {
    // Root lifecycle tasks, so `./gradlew build` also runs the checks of the build logic itself.
    base
    // Adds checkModuleDependencies to every module and runs it with `check`. See the repository guide, "Layout".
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
}

allprojects {
    group = "io.github.johnnycube.poctos"
    version = "0.1.0-SNAPSHOT"
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}

// Suppressing a visibility error (INVISIBLE_REFERENCE and its kin) would let a module call another's internals, the
// write tickets included; the compiler only warns about such a suppression. Raised to an error in every Kotlin
// compilation, main and test, it also catches a name split over a concatenation or kept in a constant. A second warning
// level for the same diagnostic fails the compiler, and the domain's WriteGateArchitectureTest keeps this flag here and
// every other copy of it, or of a flag that undoes it, out of the repository. The same in pock8s and poctos.
//
// Test compilations, and only they, may use domain-testing's TestWriteAuthority, a write authority of their own: its
// marker is internal, so no source can opt in, and this flag is the only way. domain-testing is on the debug app's
// classpath too (demo clusters), so main code must not get it. WriteGateArchitectureTest keeps the flag here.
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions.freeCompilerArgs.add("-Xwarning-level=ERROR_SUPPRESSION:error")
        if ("Test" in name) compilerOptions.freeCompilerArgs.add("-opt-in=io.github.johnnycube.poctos.domain.testing.WriteAuthorityFixture")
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
// `extra`), and writes it into its report with the fingerprint of the files it judged, then OK. The domain's jvmTest
// runs after every check with the same id, the list of every module and this script's own copy of what each module
// compiles, and its everyModuleChecksItsSourceFolders fails unless every module's report is of this build, has the
// fingerprint of the files the test collected itself and says OK; it also judges those files itself. A check switched
// off, skipped, left out, fed another map or replaced cannot pass unseen. Build scripts are trusted code, and this file
// is reviewed by hand.
val thisBuild = java.util.UUID.randomUUID().toString()
val kotlinOrAndroid = listOf(
    "org.jetbrains.kotlin.multiplatform", "org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.android",
    "com.android.application", "com.android.library", "com.android.kotlin.multiplatform.library",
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
    fun readMain(target: org.jetbrains.kotlin.gradle.plugin.KotlinTarget, javaTask: String? = null) {
        // kotlin("jvm")'s one target has no name.
        val name = target.name.ifEmpty { "jvm" }
        target.compilations.matching { it.name == "main" }.configureEach {
            val compilation = this
            val sets = provider { compilation.allKotlinSourceSets.map { it.kotlin.sourceDirectories } }
            reads("$name main, its source sets", sets.map { files(*it.toTypedArray()) }, sets)
            // Not the task provider's map, which would make the check wait for the compiler: only for what makes its sources.
            val kotlinSources = provider {
                (compilation.compileTaskProvider.get() as org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool).sources
            }
            reads("$name main, its Kotlin compiler", kotlinSources.map { files(it) }, kotlinSources)
            val jvm = compilation as? org.jetbrains.kotlin.gradle.plugin.mpp.KotlinJvmCompilation
            if (javaTask != null || jvm != null) {
                val javaSources = provider {
                    val compile = javaTask?.let { tasks.findByName(it) as? JavaCompile } ?: jvm?.compileJavaTaskProvider?.get()
                    listOfNotNull(compile?.source)
                }
                reads("$name main, its Java compiler", javaSources.map { files(*it.toTypedArray()) }, javaSources)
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
        val compilerSources = provider {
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
        reads("variant $name, its compilers", compilerSources.map { files(*it.toTypedArray()) }, compilerSources)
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

// The domain's architecture test reads every module's report of this build, so it runs after all checks. It gets the
// id, the folder of every module (a module with a Groovy or renamed build file included), and per module that compiles
// code the folders and files its main compilations read, from the providers above: never what a check was fed. The id
// changes every build, so the test never comes from a cache.
val modules = subprojects.map { it.projectDir.relativeTo(rootDir).invariantSeparatorsPath }.sorted()
val checks = subprojects.map { "${it.path}:checkSourceFolders" }
project(":domain") {
    tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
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
}
