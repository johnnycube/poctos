import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The demo cluster (spec, "The demo cluster"): made-up machines that answer from memory, for people without a cluster at hand
// and for whoever reviews the app. Common code on the domain alone: build-logic refuses any other dependency, and DemoSourcesTest
// any other main source set and any import that could reach a socket or a file. It is in every build of the app.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":domain"))
        }
        jvmTest.dependencies {
            implementation(project(":domain-testing"))
            // The demo's row and what is left of it are looked at in the app's own database.
            implementation(project(":data-db"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Every test class in a process of its own: DemoOpensNoSocketTest takes the process's sockets away, which no process gives back.
tasks.withType<Test>().configureEach { forkEvery = 1 }
