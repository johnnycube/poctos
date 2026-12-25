# Architecture

How poctos is put together, on one page. [spec.md](spec.md) has the whole design (its chapters "Architecture", "Security model" and
"Writes"), [CONTRIBUTING.md](../CONTRIBUTING.md) the rules a change has to respect and the tests that hold them, and
[decisions/](decisions/) says why some things are so.

```mermaid
flowchart TD
    app["app-android: the shell, the lock, the graph"]
    features["feature-shell, -clusters, -machines, -logs: the screens"]
    kit["ui-kit: the design system, the confirmation sheet"]
    nav[navigation]
    domain["domain: model, ports, use cases, the rules of the writes"]
    db[data-db]
    vault[data-vault]
    gateway[data-talos]
    demo["data-demo: the demo cluster"]
    channel["data-talos-writes: the write channel"]
    lib[talos-kmp]
    app --> features & db & vault & gateway & demo
    features --> kit & nav
    kit --> domain
    nav --> domain
    features --> domain
    db --> domain
    vault --> domain
    demo --> domain
    gateway --> domain & channel & lib
    channel --> domain & lib
    lib -- "gRPC over HTTP/2, mutual TLS 1.3" --> apid[apid of the Talos machines]
    db --> sqlcipher[(encrypted database)]
    vault --> keystore[(Android Keystore)]
```

Dependencies point inward. `checkModuleDependencies` fails the build for one that does not. `domain-testing` (the fakes) and
`ui-testing` are in tests only, and left out of the picture.

## Modules

- **`domain`** is pure Kotlin: what a cluster and a machine are, the ports, one class per use case, and who may write when.
- **`data-demo`** is the demo cluster, made up in memory. Its session factory and its action log stand in front of the real ones and
  answer for its id alone.
- **`data-talos`** is the only reader of talosconfigs and the only opener of sessions. It turns every `TalosException` into a
  `TalosFailure`, so no other module knows talos-kmp.
- **`data-talos-writes`** is the only code that sends a write. It alone may compile against the library's writes.
- **`data-vault`** keeps the client certificates and keys, sealed by a key in the Android Keystore that a fingerprint, a face or the
  PIN unlocks. **`data-db`** keeps the rest in SQLCipher: the clusters without their keys, and the log of the writes.
- **`ui-kit`** has everything the screens share, the text of untrusted origin and the only maker of a `Confirmation` among it.
- **`app-android`** wires it all at compile time with Metro (`AppGraph`) and has what only Android can do.
- `build-logic` has the checks of the build itself. `site` is the website, `branding` the logo; neither is part of the app.

## The way of a read

1. An unlock opens the vault and the database. `ClusterSessions` opens a session when a screen asks, at most three at a time.
2. A view model calls a use case, the use case the session, and the session makes one call to apid with a limit of ten seconds. It
   trusts the CA of the talosconfig and nothing else.
3. The answer becomes a model of `domain`. What fails is shown at its own place, and text from a machine as untrusted text.
4. A lock cancels what is running, closes the sessions and lets go of the keys. Every screen loads again after the next unlock.

## The way of a write

poctos writes two things: the reboot and the shutdown of one machine.

1. A fresh authentication opens a write window. The confirmation sheet shows what will happen and makes the `Confirmation`.
2. `SendMachineWrite` claims the machine, so that only one write runs for it, logs "started" and gets a ticket for exactly this
   write.
3. The write channel takes the ticket once. Right before the call leaves, talos-kmp asks it whether the server, the write and the
   window are still the confirmed ones.
4. What came of it is logged and followed. A write whose outcome cannot be known says so and is never sent again by itself.

## Boundaries

- The build holds the fence around the writes: what each module compiles against, snippets that must not compile, and scans of the
  source (CONTRIBUTING.md, "Writes and trust").
- A key is in the vault and in an open session only: in no database, log, message or saved state.
- The app connects to the machines of the imported clusters and to nothing else. Links open in the browser.
- What the release APK is built from is listed in an SBOM (`./gradlew writeSbom`), and the licences screen is held against it.
- Two builds of one commit give the same APK ([RELEASING.md](RELEASING.md), "Reproduce a release").
