import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The write channel of the gateway (M4-5): the only module that sends a write to a Talos node. It implements the
// domain's MachineWrites for each session of data-talos, which wires it, and checks every ticket against the app's one
// write window and the cluster the user confirmed before the call goes out. It is the one module that declares talos-kmp's
// writes artifact and opts in to its marker (step A3; checkModuleDependencies, checkCompileClasspaths and the domain's
// WriteGateArchitectureTest hold every other module to neither). JVM only, like data-talos: the fence does not hold on
// Kotlin/Native.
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

    compilerOptions { optIn.add("io.github.johnnycube.taloskmp.writes.TalosWriteApi") }

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":domain"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.talos.kmp.client)
            implementation(libs.talos.kmp.writes)
        }
        jvmTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
