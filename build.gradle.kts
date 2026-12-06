plugins {
    // Root lifecycle tasks, so `./gradlew build` also runs the checks of the build logic itself.
    base
    // Adds checkModuleDependencies to every module and runs it with `check`. See CONTRIBUTING.md, "Layout".
    id("poctos.module-dependencies")
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.metro) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.roborazzi) apply false
}

allprojects {
    group = "io.github.johnnycube.poctos"
    version = "0.1.0-SNAPSHOT"
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}

// Golden screenshots are inputs of the tests that compare against them (ui-testing's ScreenshotMatrix): a changed or
// deleted golden reruns the comparison instead of reusing a cached pass.
subprojects {
    pluginManager.withPlugin("io.github.takahirom.roborazzi") {
        tasks.withType<Test>().configureEach {
            inputs.files(fileTree("screenshots")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("screenshotGoldens")
        }
    }
}
