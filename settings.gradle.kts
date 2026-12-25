pluginManagement {
    // Build checks of this repository: the module dependency rule and the release manifest check.
    includeBuild("build-logic")
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "poctos"

// The Talos client library lives in its own repository. The app takes it from Maven Central, at the version in
// gradle/libs.versions.toml. To work on both at once, name a checkout of the library: ./gradlew -Ptaloskmp.local=../talos-kmp
// builds it from there, and Gradle replaces io.github.johnnycube:talos-kmp-* with its projects. Never in CI, where the release APK
// is built, and never with releaseApk and playBundle, the two tasks that sign (named in full, as for their keys): both refuse it here,
// before anything is built.
providers.gradleProperty("taloskmp.local").orNull?.let { checkout ->
    val ci = providers.environmentVariable("CI").orNull.let { it != null && it != "false" }
    if (ci || gradle.startParameter.taskNames.any { it.substringAfterLast(':') in setOf("releaseApk", "playBundle") }) {
        throw GradleException("CI and releases take talos-kmp from Maven Central: build without -Ptaloskmp.local. See CONTRIBUTING.md.")
    }
    includeBuild(checkout)
}

include(
    ":domain",
    ":domain-testing",
    ":navigation",
    ":data-db",
    ":data-vault",
    ":data-talos",
    ":data-talos-writes",
    ":data-demo",
    ":ui-kit",
    ":ui-testing",
    ":feature-shell",
    ":feature-clusters",
    ":feature-machines",
    ":feature-logs",
    ":app-android",
)
