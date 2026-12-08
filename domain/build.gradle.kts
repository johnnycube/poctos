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

// WriteGateArchitectureTest reads the sources and build files of every module: a change in any of them runs it again.
val repositorySources = rootProject.fileTree(rootProject.rootDir) {
    include("*/src/**/*.kt", "**/*.kts", "**/*.properties")
    exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**", ".notes/**", "site/**")
}
tasks.withType<Test>().configureEach {
    inputs.files(repositorySources).withPropertyName("repositorySources").withPathSensitivity(PathSensitivity.RELATIVE)
}
