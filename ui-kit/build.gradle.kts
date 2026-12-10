import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.roborazzi)
}

kotlin {
    // Only the confirmation sheet makes a Confirmation (P2-30): its constructors are marked internally in the domain
    // (ConfirmationMaker), and only this flag opts in. checkCompileClasspaths refuses it in every other main
    // compilation, and WriteGateArchitectureTest keeps it here.
    compilerOptions.freeCompilerArgs.add("-opt-in=io.github.johnnycube.poctos.domain.write.ConfirmationMaker")
    android {
        namespace = "io.github.johnnycube.poctos.ui"
        compileSdk {
            version = release(libs.versions.android.compile.sdk.major.get().toInt()) {
                minorApiLevel = libs.versions.android.compile.sdk.minor.get().toInt()
            }
        }
        buildToolsVersion = libs.versions.android.build.tools.get()
        minSdk = libs.versions.android.min.sdk.get().toInt()
        // Compose resources (strings, the bundled fonts) are packaged as Android resources.
        androidResources {
            enable = true
        }
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        // The multiplatform Compose test API (runComposeUiTest) is still marked experimental.
        matching { it.name.endsWith("Test") }.configureEach {
            languageSettings.optIn("androidx.compose.ui.test.ExperimentalTestApi")
        }
        commonMain.dependencies {
            api(project(":domain"))
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.compose.material3)
            api(libs.compose.components.resources)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopTest").dependencies {
            implementation(project(":ui-testing"))
        }
    }
}

/** Passes the repository root to the glyph guard; the absolute path is internal, so it stays out of the cache key. */
class RootDirArgument(@get:Internal val rootDir: File) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-Dpoctos.rootDir=${rootDir.absolutePath}")
}

// BundledGlyphsTest checks every character of ui-kit and the feature modules against the bundled fonts, and every UI
// source set, tests included, for generic font families; FontLicencesTest checks the licence texts against the NOTICE.
// Those sources and texts are inputs, so a change in any of them reruns the tests instead of reusing a cached pass.
tasks.withType<Test>().matching { it.name == "desktopTest" }.configureEach {
    inputs.files(fileTree(rootDir) { include("ui-kit/src/**", "ui-kit/licenses/**", "ui-testing/src/**", "feature-*/src/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("uiSources")
    jvmArgumentProviders += RootDirArgument(rootDir)
}

compose.resources {
    // Feature modules use the shared strings (status words, environment names, picker labels) through ui-kit's API,
    // never through this generated class, so it stays internal.
    packageOfResClass = "io.github.johnnycube.poctos.ui.resources"
}
