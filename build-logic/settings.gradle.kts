// Build logic of poctos: the module dependency rule and release manifest checks. It is an
// included build, so its plugins are compiled and tested before the app build uses them.
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "build-logic"
