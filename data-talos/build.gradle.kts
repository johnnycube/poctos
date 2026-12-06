import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Talos gateway: the only module that knows talos-kmp. It reads talosconfigs for the import review and builds the
// cluster sessions behind the domain's MachineApi. JVM only: talos-kmp's transport (OkHttp, Bouncy Castle's JSSE) is a
// JVM artifact, which Android consumes as it is.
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
        jvmMain.dependencies {
            implementation(project(":domain"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.talos.kmp.config)
            implementation(libs.talos.kmp.client)
            // Certificates of a talosconfig are read with Bouncy Castle, as talos-kmp reads them: the JDK and Android
            // name Ed25519 keys differently, and older Android cannot parse Ed25519 certificates at all.
            implementation(libs.bouncycastle.prov)
            implementation(libs.bouncycastle.pkix)
        }
        jvmTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            // The fake apid answers with the protocol types of talos-kmp, as a real node would.
            implementation(libs.talos.kmp.api)
            implementation(libs.okhttp.mockwebserver)
            implementation(libs.bouncycastle.tls)
        }
    }
}

tasks.withType<Test>().configureEach {
    // Live tests against a throwaway Talos cluster run only when this names its talosconfig (see LiveTalosTest).
    environment("POCTOS_IT_TALOSCONFIG", System.getenv("POCTOS_IT_TALOSCONFIG") ?: "")
}
