import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The write channel of the gateway (M4-5): the only module that sends a write to a Talos node. It implements the
// domain's MachineWrites for each session of data-talos, which wires it, and checks every ticket against the app's one
// write window and the cluster the user confirmed before the call goes out. Step A2 built it on talos-kmp's read
// artifacts; step A3 moves it to the library's writes artifact, which only this module may declare
// (checkModuleDependencies, checkCompileClasspaths). JVM only, like data-talos.
//
// Metro builds the channel in the app's graph (spec, "The write channel"): its constructor is private, so a second
// channel needs Metro's generated factory, which the domain's suppression rule keeps out of reach.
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

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":domain"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.talos.kmp.client)
        }
        jvmTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
