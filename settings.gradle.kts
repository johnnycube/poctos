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
// builds it from there, and Gradle replaces io.github.johnnycube:talos-kmp-* with its projects. Never in CI or for a release:
// releaseApk and playBundle, the two tasks that sign (named in full, as for their keys), refuse it.
providers.gradleProperty("taloskmp.local").orNull?.let { checkout ->
    if (gradle.startParameter.taskNames.any { it.substringAfterLast(':') in setOf("releaseApk", "playBundle") }) {
        throw GradleException("A release takes talos-kmp from Maven Central: build it without -Ptaloskmp.local. See CONTRIBUTING.md.")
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
