plugins {
    // Root lifecycle tasks, so `./gradlew build` also runs the checks of the build logic itself.
    base
    // Adds checkModuleDependencies to every module and runs it with `check`. See CONTRIBUTING.md, "Layout".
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
// write gate's tickets included; the compiler only warns about such a suppression. Raised to an error in every Kotlin
// compilation, main and test, it also catches a name split over a concatenation or kept in a constant. The domain's
// WriteGateArchitectureTest keeps this flag here and every other copy of it, or of a flag that undoes it, out of the
// repository. As pock8s does.
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions.freeCompilerArgs.add("-Xwarning-level=ERROR_SUPPRESSION:error")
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

// Where main code comes from (review R2-3): the architecture tests scan every Kotlin file outside the build output and
// the test source sets, so no main compilation may read from elsewhere. checkSourceFolders (build-logic) runs with
// check and judges what each main compilation reads: its source sets' directories and its compile task's sources, and
// an Android module's variants' Kotlin and Java directories. A test-named folder made a dependency of a main set, or
// added through the variant API, fails it.
//
// Tamper-evident (review R3-3): every check gets this build's id, new in every build, and writes it into its report,
// which ends in OK. The domain's jvmTest runs after every module's check, with the same id, and its
// WriteGateArchitectureTest fails unless every module's report is of this build and OK: a check switched off, skipped
// or left out cannot pass unseen. Build scripts are trusted code, and this file is reviewed by hand.
val thisBuild = java.util.UUID.randomUUID().toString()
val kotlinOrAndroid = listOf(
    "org.jetbrains.kotlin.multiplatform", "org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.android",
    "com.android.application", "com.android.library", "com.android.kotlin.multiplatform.library",
)
subprojects {
    val sourceFolders = tasks.register<io.github.johnnycube.poctos.buildlogic.CheckSourceFolders>("checkSourceFolders") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails if a main compilation reads code from a folder the architecture tests do not scan."
        buildId.set(thisBuild)
        moduleDirectory.set(projectDir.absolutePath)
        compilesCode.convention(false)
        report.set(layout.buildDirectory.file("reports/source-folders.txt"))
    }
    tasks.matching { it.name == LifecycleBasePlugin.CHECK_TASK_NAME }.configureEach { dependsOn(sourceFolders) }
    kotlinOrAndroid.forEach { id -> pluginManager.withPlugin(id) { sourceFolders.configure { compilesCode.set(true) } } }
    fun readMain(target: org.jetbrains.kotlin.gradle.plugin.KotlinTarget) {
        target.compilations.matching { it.name == "main" }.configureEach {
            val compilation = this
            sourceFolders.configure {
                read.put("${target.name} main, its source sets", provider {
                    compilation.allKotlinSourceSets.flatMap { it.kotlin.sourceDirectories.files }.map { it.absolutePath }.sorted()
                })
                read.put("${target.name} main, its compiler", provider {
                    val compile = compilation.compileTaskProvider.get() as org.jetbrains.kotlin.gradle.tasks.KotlinCompileTool
                    compile.sources.files.map { it.absolutePath }.sorted()
                })
            }
        }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension>().targets.configureEach { readMain(this) }
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        readMain(extensions.getByType<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>().target)
    }
    fun readVariant(name: String, sources: com.android.build.api.variant.Sources) {
        sourceFolders.configure {
            listOfNotNull(sources.kotlin?.let { "Kotlin" to it }, sources.java?.let { "Java" to it }).forEach { (language, folders) ->
                read.put("variant $name, its $language", folders.all.map { all -> all.map { it.asFile.absolutePath }.sorted() })
            }
        }
    }
    pluginManager.withPlugin("com.android.application") {
        extensions.getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources) }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.getByType<com.android.build.api.variant.LibraryAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources) }
    }
    pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
        extensions.getByType<com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension>()
            .onVariants { variant -> readVariant(variant.name, variant.sources) }
    }
}

// The domain's architecture test reads every module's report of this build, so it runs after all checks, gets the id,
// and counts every build file and properties file as an input: a cached pass cannot hide a changed build file.
project(":domain") {
    tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
        dependsOn(rootProject.subprojects.map { "${it.path}:checkSourceFolders" })
        systemProperty("poctos.buildId", thisBuild)
        inputs.property("buildId", thisBuild)
        inputs.files(
            rootProject.fileTree(rootDir) {
                include("**/*.properties", "**/*.gradle", "**/*.kts")
                exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**", "**/.git/**", "**/node_modules/**", ".notes/**")
            },
        ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("buildFiles")
    }
}
