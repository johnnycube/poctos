import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Screenshot and Compose test helpers for every UI module: the size class by theme matrix, Roborazzi capture with the
// shared golden layout. A test-only module (build-logic, ModuleKind.UI_TESTING): production code never depends on it.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        getByName("desktopMain").dependencies {
            api(project(":ui-kit"))
            api(libs.compose.ui.test)
            api(libs.roborazzi.compose.desktop)
            api(compose.desktop.currentOs)
            api(kotlin("test"))
        }
    }
}
