import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Hand-written fakes of every domain port, a controllable clock and fixtures. Used only from tests
// (`commonTest` of domain, adapters and features); never a dependency of production code.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // The test fixture TestWriteAuthority builds a write authority of its own through the domain's test entries, which
    // are marked internally (SecondWriteAuthority): only this flag opts in, and WriteGateArchitectureTest keeps it here.
    compilerOptions.freeCompilerArgs.add("-opt-in=io.github.johnnycube.poctos.domain.write.SecondWriteAuthority")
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
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
