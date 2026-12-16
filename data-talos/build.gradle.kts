import java.io.ByteArrayOutputStream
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
            // The write channel (M4-5): the sessions take their MachineWrites from it, and send no write themselves.
            implementation(project(":data-talos-writes"))
            // Certificates of a talosconfig are read with Bouncy Castle, as talos-kmp reads them: the JDK and Android
            // name Ed25519 keys differently, and older Android cannot parse Ed25519 certificates at all.
            implementation(libs.bouncycastle.prov)
            implementation(libs.bouncycastle.pkix)
        }
        jvmTest.dependencies {
            implementation(project(":domain-testing"))
            // The live test that really reboots a machine keeps its action log in the app's own database.
            implementation(project(":data-db"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            // The fake apid answers with the protocol types of talos-kmp, as a real node would.
            implementation(libs.talos.kmp.protocol)
            implementation(libs.talos.kmp.testing)
            implementation(libs.okhttp.mockwebserver)
            implementation(libs.bouncycastle.tls)
        }
    }
}

// MinifiedGatewayTest: the gateway and everything it runs on, shrunk by R8 with the rules of the release build and run on
// the JVM. R8 is the one the Android Gradle plugin runs for the app: it ships inside the plugin's builder artifact, so
// this needs no dependency the build does not already verify.
val r8 = configurations.create("r8") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    r8("com.android.tools.build:builder:${libs.versions.agp.get()}")
}

val jvmCompilations = kotlin.jvm().compilations
val minifiedProbeJar = tasks.register<Jar>("minifiedProbeJar") {
    description = "The entry point of MinifiedGatewayTest, alone: the rest of the test classes must not reach R8."
    archiveClassifier = "minified-probe"
    from(jvmCompilations["test"].output.classesDirs) { include("**/MinifiedProbe*.class") }
}
// What R8 shrinks, and what MinifiedGatewayTest runs as it is to compare the two.
val gatewayProgram = files(tasks.named("jvmJar"), jvmCompilations["main"].runtimeDependencyFiles, minifiedProbeJar)
val minifyGateway = tasks.register<JavaExec>("minifyGateway") {
    group = "verification"
    description = "Shrinks the gateway's runtime classpath with R8 and the release build's rules, for MinifiedGatewayTest."
    val program = gatewayProgram
    val rules = files(rootProject.file("app-android/proguard-rules.pro"), "src/jvmTest/r8/probe.pro")
    val jar = layout.buildDirectory.file("minified-gateway/r8.jar")
    inputs.files(program).withPropertyName("program").withNormalizer(ClasspathNormalizer::class)
    inputs.files(rules).withPropertyName("rules").withPathSensitivity(PathSensitivity.NONE)
    outputs.file(jar).withPropertyName("jar")
    classpath = r8
    mainClass = "com.android.tools.r8.R8"
    // Without a limit the JVM may take a quarter of the machine's memory, and R8 does: 5.9 GB beside Gradle's own heap
    // stalled a whole build that was capped at 10 GB.
    maxHeapSize = "2g"
    // R8 notes every rule that matches nothing here (android.util.Log) and every resource two jars share: its output is
    // shown only when it fails.
    val output = ByteArrayOutputStream()
    standardOutput = output
    errorOutput = output
    isIgnoreExitValue = true
    doLast {
        if (executionResult.get().exitValue != 0) throw GradleException("R8 failed:\n$output")
    }
    argumentProviders.add(
        CommandLineArgumentProvider {
            // Class files out, not dex; the JDK that runs R8 is the library the classes are shrunk against.
            listOf("--classfile", "--release", "--output", jar.get().asFile.path, "--lib", System.getProperty("java.home")) +
                rules.files.flatMap { listOf("--pg-conf", it.path) } +
                program.files.map { it.path }
        },
    )
}
val minifiedGatewayJar = tasks.register<Jar>("minifiedGatewayJar") {
    description = "R8's output as the JVM can run it and as Android would see it."
    destinationDirectory = layout.buildDirectory.dir("minified-gateway")
    archiveFileName = "gateway.jar"
    from(zipTree(minifyGateway.map { it.outputs.files.singleFile })) {
        // R8 copies what is not a class. Bouncy Castle's jar signatures no longer match, and an APK has neither them nor
        // the classes for newer JDKs, which would replace the shrunk ones on this JVM.
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF", "META-INF/versions/**")
    }
}

tasks.withType<Test>().configureEach {
    val jar = minifiedGatewayJar.flatMap { it.archiveFile }
    inputs.files(jar).withPropertyName("minifiedGateway").withNormalizer(ClasspathNormalizer::class)
    inputs.files(gatewayProgram).withPropertyName("plainGateway").withNormalizer(ClasspathNormalizer::class)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-Dpoctos.minifiedGateway=${jar.get().asFile.path}", "-Dpoctos.plainGateway=${gatewayProgram.asPath}")
        },
    )
    // Live tests against a throwaway Talos cluster run only when this names its talosconfig (see LiveTalosTest).
    environment("POCTOS_IT_TALOSCONFIG", System.getenv("POCTOS_IT_TALOSCONFIG") ?: "")
    // The live write test sends writes that Talos refuses in docker, only when this names a talosconfig (LiveTalosWritesTest).
    environment("POCTOS_IT_WRITE_TALOSCONFIG", System.getenv("POCTOS_IT_WRITE_TALOSCONFIG") ?: "")
    // The follower watches a throwaway machine that talos-kmp's test reboots, only when this names it (LiveVmFollowTest).
    environment("POCTOS_IT_VM", System.getenv("POCTOS_IT_VM") ?: "")
    // poctos itself reboots and shuts down a throwaway machine, only when this names the two of them (LiveVmWriteTest).
    environment("POCTOS_IT_VM_WRITE", System.getenv("POCTOS_IT_VM_WRITE") ?: "")
    // LiveWriteGuardTest reads every source of the repository: the root build file declares them (repositoryFiles).
}
