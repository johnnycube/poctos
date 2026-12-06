import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.roborazzi)
}

kotlin {
    android {
        namespace = "io.github.johnnycube.poctos.feature.shell"
        compileSdk {
            version = release(libs.versions.android.compile.sdk.major.get().toInt()) {
                minorApiLevel = libs.versions.android.compile.sdk.minor.get().toInt()
            }
        }
        buildToolsVersion = libs.versions.android.build.tools.get()
        minSdk = libs.versions.android.min.sdk.get().toInt()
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
            implementation(project(":domain"))
            implementation(project(":navigation"))
            implementation(project(":ui-kit"))
            implementation(libs.compose.components.resources)
            implementation(libs.lifecycle.viewmodel)
            implementation(libs.lifecycle.viewmodel.savedstate)
            implementation(libs.lifecycle.runtime.compose)
            // The drill stack is saved as JSON in the SavedStateHandle, so it survives process death.
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.compose.ui.test)
        }
        getByName("desktopTest").dependencies {
            implementation(project(":ui-testing"))
        }
    }
}

compose.resources {
    packageOfResClass = "io.github.johnnycube.poctos.feature.shell.resources"
}
