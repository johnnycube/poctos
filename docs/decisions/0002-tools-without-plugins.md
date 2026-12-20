# 0002: Checks run from pinned artifacts, not from Gradle plugins

Status: accepted (20 December 2026)

## Context

A Gradle plugin runs inside the build, with access to everything the build has, and the build on the maintainer's computer signs
the release. Linter, licence check and SBOM all come as plugins of different authors. talos-kmp decided the same question
(its decision 0006).

## Decision

- A tool that has a command line runs from its artifact on Maven Central in a JVM of its own, as ktlint and detekt do.
  `gradle/verification-metadata.xml` has the checksums.
- What Gradle itself knows is read with a few lines of our own in `build-logic`, with tests: the SBOM, the licences and the unused
  dependencies.
- Tools that need no Gradle (secret scan, workflow lint, vulnerability scan) are named in `mise.toml`, with their checksums in
  `mise.lock`.
- The plugins that remain make the app (Android, Kotlin, Compose, Metro, SQLDelight), compare its screenshots (Roborazzi) or measure
  the coverage (Kover, by JetBrains).

## Consequences

- We keep some build code ourselves that a plugin would bring.
- fleetlint knows the plugins and not our tasks, so `.fleetlint.yaml` names those.
