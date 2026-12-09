import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.metro)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.metro.runtime)
        }
        commonTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
        }
    }
}

// The compile-time fence around the write authority (review of 9 December 2026): CapabilityFenceTest compiles the
// snippets in src/jvmTest/fence with the build's own Kotlin compiler against the domain and domain-testing, and checks
// every diagnostic by name, file and line. It runs in a task of its own, with its own heap, as part of check.
val fenceCompiler: Configuration by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    fenceCompiler("org.jetbrains.kotlin:kotlin-compiler-embeddable:${libs.versions.kotlin.get()}")
}

val jvmTestTask = tasks.named<Test>("jvmTest")
jvmTestTask.configure { filter { excludeTestsMatching("*.CapabilityFenceTest") } }

val capabilityFence by tasks.registering(Test::class) {
    description = "Compiles forged write capabilities and checks that the compiler refuses them."
    group = "verification"
    val jvmTest = jvmTestTask.get()
    testClassesDirs = jvmTest.testClassesDirs
    classpath = jvmTest.classpath
    useJUnit()
    filter { includeTestsMatching("*.CapabilityFenceTest") }
    maxHeapSize = "1g"
    val compiler = fenceCompiler
    val snippetClasspath = kotlin.jvm().compilations.getByName("test").runtimeDependencyFiles
    val snippets = layout.projectDirectory.dir("src/jvmTest/fence")
    inputs.files(compiler).withPropertyName("fenceCompiler").withNormalizer(ClasspathNormalizer::class.java)
    inputs.files(snippetClasspath).withPropertyName("fenceClasspath").withNormalizer(ClasspathNormalizer::class.java)
    inputs.dir(snippets).withPropertyName("fenceSnippets")
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dpoctos.fence.compiler=${compiler.files.joinToString(File.pathSeparator)}",
                "-Dpoctos.fence.classpath=${snippetClasspath!!.files.joinToString(File.pathSeparator)}",
                "-Dpoctos.fence.snippets=${snippets.asFile.absolutePath}",
            )
        },
    )
}

tasks.named("check") { dependsOn(capabilityFence) }
