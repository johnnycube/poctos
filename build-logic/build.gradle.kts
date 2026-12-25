import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

// Same bytecode level as the app modules, whatever JDK runs Gradle.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

gradlePlugin {
    plugins {
        create("moduleDependencies") {
            id = "poctos.module-dependencies"
            implementationClass = "io.github.johnnycube.poctos.buildlogic.ModuleDependenciesPlugin"
        }
    }
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation(gradleTestKit())
}

tasks.test {
    useJUnitPlatform()
    // ReleaseSigningTest reads the release certificate's fingerprint in the documents and the tools, and how the build files use the keys.
    inputs.files(
        "../SECURITY.md",
        "../docs/RELEASING.md",
        "../.github/workflows/verify-release.yml",
        "../tools/sign-release.py",
        "../app-android/build.gradle.kts",
        "../settings.gradle.kts",
    )
}
