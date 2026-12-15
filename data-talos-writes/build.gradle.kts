import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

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

    // Kotlin's built-in ABI validation: the module's public API is recorded in api/ and `check` fails when it changes.
    // After a deliberate API change, run `./gradlew :data-talos-writes:updateKotlinAbi` and commit the dump.
    // WriterBytecodeTest reads it: no public declaration may name a type of talos-kmp's writes artifact, so the gateway,
    // which may not compile against that artifact, never needs it.
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation { }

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
            implementation(libs.talos.kmp.testing)
        }
    }
}

// WriterBytecodeTest reads the committed ABI dump, which checkKotlinAbi ties to the compiled code.
tasks.named<Test>("jvmTest") {
    val api = layout.projectDirectory.dir("api")
    inputs.dir(api).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("apiDump")
    systemProperty("poctos.writes.apiDir", api.asFile.absolutePath)
    // After a dump update in the same build: `./gradlew updateKotlinAbi build` tests the dump just written.
    mustRunAfter("updateKotlinAbi")
}
