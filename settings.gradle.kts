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

// The Talos client library lives in its own repository. During development it is built from the sibling checkout, so a
// change in the library is visible in the app at once. Gradle replaces io.github.johnnycube:talos-kmp-* with the
// included projects.
includeBuild("../talos-kmp")

include(
    ":domain",
    ":domain-testing",
    ":navigation",
    ":data-db",
    ":data-vault",
    ":data-talos",
    ":data-talos-writes",
    ":ui-kit",
    ":ui-testing",
    ":feature-shell",
    ":feature-clusters",
    ":feature-machines",
    ":feature-logs",
    ":app-android",
)
