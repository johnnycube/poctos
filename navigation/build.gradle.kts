import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Routes shared by all features: pure Kotlin, kotlinx.serialization core only (no format, no Compose), so a route can
// be saved by any navigation library and features never depend on each other.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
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
            api(project(":domain"))
            api(libs.kotlinx.serialization.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // A format is needed to prove the round trip; production code stays format-free.
            implementation(libs.kotlinx.serialization.json)
        }
    }
}
