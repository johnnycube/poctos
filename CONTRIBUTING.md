# Contributing to poctos

poctos is an Android app that reads Talos Linux clusters from a phone or a tablet, and reboots or shuts down one machine
behind a write window. It is Kotlin Multiplatform with Compose Multiplatform, under the Apache License 2.0, and provided as is,
without warranty. This file says how to build and test it, how to send a change, and which rules the code follows. The
[README](README.md) says what the app does, [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) on one page how it is put together,
[docs/spec.md](docs/spec.md) how and why in full (it is the source of truth), [docs/ROADMAP.md](docs/ROADMAP.md) what is planned
and what is not, and [docs/decisions/](docs/decisions/) why some things are as they are.

The sibling app [pock8s](https://pock8s.johanneskueber.com/) shows Kubernetes, poctos the machines underneath. Both keep the
same security model and the same design language, so a rule that names pock8s holds in both.

Never put a talosconfig, a key, a QR code of one, or a log or screenshot with your own addresses into an issue, a pull
request or a test. Report a vulnerability privately, see [SECURITY.md](SECURITY.md).

## Sending a change

1. For anything larger than a small fix, open an issue first. Some things are left out on purpose (the spec's "Decided for
   later versions" and the roadmap), and it is better to know before the work is done.
2. Fork the repository and make a branch from `main`. One subject per pull request.
3. Write the test first. A bug fix starts with a test that fails without it. A change without a test is not merged.
4. Run `./gradlew build detektCheck`. It must pass; CI runs the same.
5. A change that a user notices updates the guide in `site/content` in the same commit. A change of what the spec says
   updates the spec.
6. Keep commits small and coherent, with a plain message in the imperative and the reason in its body.
7. Open the pull request against `main` and say what you ran, and what you did not.

What you send is under the Apache License 2.0 like the rest, as section 5 of the [license](LICENSE) says. The
[code of conduct](CODE_OF_CONDUCT.md) holds for everybody here.

## Building and testing

You need Linux on x86-64, JDK 27, Python 3 and the Android SDK. Other systems are not set up: the sums of the dependency
verification are those of a Linux host. `mise.toml` names the JDK and the tools CI uses: with [mise](https://mise.jdx.dev),
`mise trust && mise install` gets them, and `mise exec -- prek install` lets the checks of `.pre-commit-config.yaml` (whitespace,
secrets, ktlint, the workflows, fleetlint) run on each commit, in a few seconds. The Gradle wrapper fetches the rest.

### The first build

poctos takes the Talos API client library, talos-kmp, from Maven Central, at the version in `gradle/libs.versions.toml`.
Gradle checks its files against their sums like those of any other library (see "Dependencies").

```
git clone https://github.com/johnnycube/poctos
cd poctos
export JAVA_HOME=<JDK 27>
export ANDROID_HOME=<Android SDK>            # or a file local.properties here with the line sdk.dir=<Android SDK>
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install "platforms;android-37.2" "build-tools;37.0.0"
./gradlew :app-android:assembleDebug
```

The numbers of the two packages are those in `gradle/libs.versions.toml`. `sdkmanager` comes with the SDK's command line
tools, and asks you to accept their licences once. The debug APK in `app-android/build/outputs/apk/debug` has the demo
cluster, as every build does (**Try the demo cluster** on Home), so you need no cluster to try it.
A debug app installed before the demo cluster came has three other made-up clusters, which no longer open: remove them on Home.

### Working on talos-kmp at the same time

If a change needs a change of the library too, build the app against a checkout of it. The Gradle property
`taloskmp.local` names the folder, and Gradle then builds the library from there instead of taking it from Maven Central:

```
git clone https://github.com/johnnycube/talos-kmp ../talos-kmp
./gradlew build -Ptaloskmp.local=../talos-kmp
```

It is never on by default, and CI and releases never use it: the build refuses it wherever `CI` is set, and with `releaseApk` and
`playBundle`. With it, the licence
index check (`verifyLicenceIndex`) leaves out two checks of the talos-kmp entry: that each of its modules is on the
classpath, because a checkout names them without `-jvm`, and that its notice equals the one in the library's jars,
because a checkout builds jars without it. Every other check of the index runs as always. The library's own build needs its sums in `gradle/verification-metadata.xml` too; a library commit that uses
other versions than the release needs them written again. A change of the app that needs a library change waits for a
release of the library, and then names the new version in `gradle/libs.versions.toml`.

### Every day

```
export JAVA_HOME=<JDK 27>
./gradlew build                              everything: tests, screenshots, lint, the fences, debug and release APKs
./gradlew detektCheck                        looks for faults, with the rules of config/detekt.yml; not part of build
./gradlew ktlintFormat                       fixes what ktlint can fix; build fails on the rest
./gradlew :domain:jvmTest                    the fast loop for the domain
./gradlew :domain:jvmTest --tests '*WriteDecisionsTest'   one test class
./gradlew :data-talos:jvmTest                the gateway against a fake apid, also shrunk by R8
./gradlew :data-talos-writes:jvmTest         the write channel: its refusals, WriterBytecodeTest, WritesArchitectureTest
./gradlew :feature-machines:desktopTest      the UI tests and screenshots of one module
./gradlew :app-android:assembleDebug         a debug APK
./gradlew :app-android:verifyMinifiedIsRelease   the release code for an emulator, checked
./gradlew checkModuleDependencies            the module rule only
./gradlew checkCompileClasspaths checkWriteFence checkConfirmationFence   the write and confirmation fences only
./gradlew :domain:koverHtmlReport            which lines the tests of a module run; koverVerify, part of build, holds the bounds
./gradlew checkUnusedDependencies verifyLicenceIndex writeSbom   what the app is built from, see "Dependencies"
./gradlew -p build-logic test                the tests of the build's own checks
./gradlew :feature-machines:recordRoborazziDesktop   new golden screenshots of that module, see "Screenshots"
./gradlew :data-db:generateCommonMainPoctosDatabaseSchema   after a schema change; run it on its own
./gradlew :data-talos-writes:updateKotlinAbi after a deliberate change of the write channel's public API
tools/check-release.py v1.0.0                 whether HEAD can become that release (docs/RELEASING.md)
tools/check-library-signatures.py            talos-kmp's files on Maven Central: their sums, and signed by its key
tools/compare-apks.py A B                    two APKs or built checkouts, byte for byte but the signature
tools/sign_release_test.py                   the signing of a release, with a key made for the test; needs ANDROID_HOME
site/check-offline.sh                        builds the website without network and checks it, see "The website"
```

Once the dependencies are there, no test of `build` needs the internet, a cluster or a key of yours. `build` signs nothing:
only an invocation that names the task `releaseApk` or `playBundle` in full signs and reads a key. What GitHub publishes is not signed
by Gradle: [docs/RELEASING.md](docs/RELEASING.md) has the steps.

### Screenshots

Screenshots render on the desktop JVM with Roborazzi, no emulator. The goldens are in
`<module>/screenshots/<name>/<size>-<theme>.png`, and every test run compares with them, so `build` fails on a visual change.
After an intended change, record the goldens of the module (`./gradlew :feature-machines:recordRoborazziDesktop`, or
`recordRoborazziDesktop` for all), look at every changed image, and commit them with the code. Every screen has goldens at
compact, medium and expanded width, in light and dark (`ScreenshotMatrix`). A dialog makes a second compose root and cannot
be captured: use the `Overlay` of `ui-kit`.

### On an emulator

A release build refuses a Keystore that is software only, as an emulator's is. A debug build accepts it and says so. The
build type `minified` is the release code for an emulator, under its own application id, and is never published:
`verifyMinifiedIsRelease` fails unless its files are those of the release APK, but for the manifest, the resource table and
the signature. `src/minified` holds nothing else than that check names, and there is no `src/release`.

The instrumented tests need an emulator with a PIN (`adb shell locksettings set-pin 1111`) and are not part of `build`:
`:data-db:connectedAndroidDeviceTest`, `:data-vault:connectedAndroidDeviceTest` and `:app-android:connectedDebugAndroidTest`.
Set `ANDROID_SERIAL` when more than one device is connected. Every window has `FLAG_SECURE`, so `adb exec-out screencap` is
black; `adb emu screenrecord screenshot <file>.png` captures the emulator's display.

### Live tests

These run against a real Talos. `build` and CI skip them, because the variable that turns each on is not set. **The rule:
never reboot a real machine.** A write test runs against Talos in docker, where Talos refuses the write, or against virtual
machines that the run made itself. Nothing may loosen a guard, and no guard may be pointed at another machine.

| Test | Variable | What it may touch |
| --- | --- | --- |
| `LiveTalosTest` | `POCTOS_IT_TALOSCONFIG` | Reads a throwaway cluster with an `os:reader` talosconfig |
| `LiveTalosWritesTest`, `LiveWriteChannelTest` | `POCTOS_IT_WRITE_TALOSCONFIG` | Sends nothing unless every node says that it runs in docker, on Talos 1.12 or newer (`LiveWriteGuard`). No option lifts that |
| `LiveVmFollowTest` | `POCTOS_IT_VM` | Only reads, with `os:reader` through `127.0.0.1`, one throwaway machine in QEMU while talos-kmp's `LiveVmWriteTest` writes to it. Start this test first |
| `LiveVmWriteTest` | `POCTOS_IT_VM_WRITE` | Reboots and shuts down the worker of two throwaway machines in QEMU. `VmPairGuard` judges every ticket right before it is sent: `127.0.0.1` alone, the CA of the run, the two QEMU processes with the script's command lines word for word, exactly these two machines in the cluster, and the run's worker as the target. What is missing or different sends nothing. About 50 minutes |

A live cluster comes from `LiveCluster` alone, the one source beside the build scripts that reads the environment. It hands
out sessions with writes only after the guard said yes to the cluster's own answers. `LiveWriteGuardTest` fails on any other
way: a source that reads the environment, or a test that names `TalosconfigImport`, `TalosSessionFactory` or `TalosClient(s)`
without being listed there. `VmPairGuardTest` plants each fault of the pair alone.

```
D=$(mktemp -d)                               # nothing goes to ~/.talos or ~/.kube
HOME=$D talosctl cluster create docker --name poctos-test --state $D/state --talosconfig-destination $D/talosconfig \
  --subnet 10.57.0.0/24 --workers 1
HOME=$D talosctl --talosconfig $D/talosconfig -e 10.57.0.2 -n 10.57.0.2 config new $D/reader --roles os:reader
POCTOS_IT_TALOSCONFIG=$D/reader ./gradlew --no-build-cache :data-talos:jvmTest --tests '*LiveTalosTest*' --rerun
HOME=$D talosctl cluster destroy --name poctos-test --state $D/state; rm -rf $D

# talos_vm.py is talos-kmp's: these lines need a checkout of talos-kmp beside poctos.
python3 ../talos-kmp/compatibility/talos_vm.py create DIR            # --worker for LiveVmWriteTest
POCTOS_IT_VM=DIR ./gradlew --no-build-cache :data-talos:jvmTest --rerun --tests '*LiveVmFollowTest*' -i
POCTOS_IT_VM_WRITE=DIR ./gradlew --no-build-cache :data-talos:jvmTest --rerun --tests '*.LiveVmWriteTest' -i
python3 ../talos-kmp/compatibility/talos_vm.py destroy DIR
```

`LiveWriteChannelTest` also needs apid's certificate to name `::1`. Add it only on the throwaway docker cluster, never on a
real node, because the patch stays in the machine config:
`talosctl --talosconfig $D/talosconfig -n 10.57.0.2 patch mc --mode no-reboot --patch '{"machine":{"certSANs":["::1"]}}'`.

### Dependencies

Everything that Gradle resolves, for the app, talos-kmp among it, and for build-logic, is checked against the SHA-256 sums in
`gradle/verification-metadata.xml`. No key and no group is trusted. Not covered are the Android SDK packages, the JDK and the
actions, which are pinned by commit. After a change of a version, of a plugin, of Kotlin or of what talos-kmp depends on,
write the sums again on Linux with empty caches, without `taloskmp.local`, and review the diff before you commit it:

```
tmp=$(mktemp -d -p ~/.cache)   # on disk: the fresh Gradle home holds several GB
GRADLE_USER_HOME=$tmp/gradle ./gradlew --no-daemon --write-verification-metadata sha256 \
  help clean build detektCheck koverHtmlReport writeSbom assembleAndroidTest assembleAndroidDeviceTest
rm -rf "$tmp"
./gradlew clean                # the outputs still name files of the deleted Gradle home
```

The sums say that a file is the one that was downloaded when they were written, not who made it. For talos-kmp
`tools/check-library-signatures.py` says that: it downloads the files these sums belong to and checks their signatures with the key in
`gradle/talos-kmp.asc`. CI and the release workflow run it.

Renovate proposes updates (`renovate.json`): a version that is a week old, a security fix at once, and nothing is merged by itself.
It may not write the sums; then its pull request fails until you have written them as above.

The build reads what the release APK is built from. A library under a licence that `Licences` in build-logic does not allow, or
another one than the licences screen says, fails it, and so does a jar that is added as a file, or a library that the code does not
use: the root build file lists the few that are needed all the same. `writeSbom` lists them for a release. The workflow "Vulnerabilities" looks them up, and what the build
itself uses, on pull requests and each week. The same by hand:

```
./gradlew writeSbom
mise exec -- osv-scanner scan source --offline-vulnerabilities --download-offline-databases --no-resolve \
  --config app-android/osv-scanner.toml --lockfile app-android/build/outputs/sbom/poctos-<version>.cdx.json
mise exec -- grype sbom:app-android/build/outputs/sbom/poctos-<version>.cdx.json --config app-android/grype.yaml --fail-on negligible
```

Grype knows the C code in the native libraries. Its database takes some 4 GB; `GRYPE_DB_CACHE_DIR` and `TMPDIR` say where.

A finding in what the app ships is fixed before the next release. Where R8 leaves the code at fault out of the APK, it may be accepted
for a time in `app-android/osv-scanner.toml`; one in the build's own tools in `gradle/osv-scanner.toml`. Each has a reason and a date.
One in SQLite or LibTomCrypt goes to `app-android/grype.yaml`, with the version it was looked at for.

Never add an entry without knowing why the file changed. CameraX and ZXing stay at the versions of pock8s.

### Workflows and releases

Actions are pinned by commit, with the version in a comment. `actionlint` and `zizmor` check the workflows, in the hook and in CI. The
step "Fit the build into the runner" stands in three workflows; keep the copies the same. `release.yml` builds a pushed version tag and
leaves the unsigned APK and the unsigned bundle for Google Play in a draft release; the maintainer signs both on their own computer with
`scripts/release.sh`. No workflow signs or needs a secret. A release or upload key, its password or the service account for Google Play
never enters the repository, GitHub, a log or a command line.

Two builds of one commit give the same unsigned APK ([docs/RELEASING.md](docs/RELEASING.md), "Reproduce a release"). So no
date, path, commit, host name or anything else of the machine may enter a resource, an asset or the code. After a change of the
Android Gradle plugin, of Kotlin or of a code generator, compare two builds of different folders with `tools/compare-apks.py`.

## Modules

| Module | Content | May depend on |
| --- | --- | --- |
| `domain` | Model, ports, sessions, use cases, and the rules of the writes. Pure Kotlin: no platform code, no YAML, no JSON | coroutines, the Metro runtime |
| `domain-testing` | Hand-written fakes of every port, `TestTime`, fixtures, the clusters of the tests. Tests only | `domain` |
| `navigation` | `Route`, `DrillStack`, `Navigator` | `domain`, kotlinx.serialization |
| `data-db` | The encrypted database: clusters, the action log, the sort of a list | `domain` |
| `data-vault` | Android only: the vault on the Keystore, the biometric prompt, the authentication that opens a write window | `domain` |
| `data-talos` | The gateway: reads talosconfigs, opens sessions, and maps a `TalosException` to a `TalosFailure` in one place. It sends no write itself. JVM target, which Android uses | `domain`, `data-talos-writes`, `talos-kmp` |
| `data-talos-writes` | The write channel, the only code that sends a write. JVM target | `domain`, `talos-kmp` |
| `data-demo` | The demo cluster: its row, its machines, its sessions and the end of its writes, all in memory. No network, no file, no Talos API | `domain` |
| `ui-kit` | The design system, `UntrustedText`, and the confirmation sheet, the only maker of a `Confirmation` | `domain`, `navigation`, Compose |
| `ui-testing` | `ScreenshotMatrix`, `RecreationTester`, `walkByTab`. Tests only | `domain`, `navigation`, `ui-kit` |
| `feature-shell`, `feature-clusters`, `feature-machines`, `feature-logs` | The screens: Home, the settings and About; the import; members and machines; logs | `domain`, `navigation`, `ui-kit` |
| `app-android` | The Android shell, the Metro graph, the app lock, the clipboard, the pickers and the scanner | everything but `domain-testing` and `ui-testing` |
| `branding`, `site` | The logo and its generators; the website and the guide. Not part of the Gradle build | |

- Dependencies point inward: features and adapters depend on `domain`, never on each other. Features call use cases only.
- `checkModuleDependencies`, part of `check`, enforces the last column. A module is classified by its name (`data-*`,
  `feature-*`, `app-*`); a name that fits no layer fails. A new kind of module goes into `ModuleDependencyRules.kt`.
- Only `data-talos` and `data-talos-writes` know `talos-kmp`. The tests of `data-talos`, and no production code, may use
  `data-db`, as the live write test needs the real action log.
- No build of the app holds a fake: the build fails when one reaches `domain-testing`. The demo cluster is app code, in
  `data-demo`.
- A use case is one class with one `operator fun invoke`, ports in its constructor and a test class of its own. Metro wires
  everything at compile time in `AppGraph`.
- Sessions are pull-based: a screen asks, the session answers once. `ClusterSessions.revision` moves after an unlock or a
  granted permission, and every screen loads again by itself. State flows one way: intent, use case, state.
- The root build file reads the model through `modelRead(users) { … }` before any task runs, and a task's inputs evaluate only
  `taken()`. Under `org.gradle.parallel` a provider that reads the model while tasks run races with other modules, and an
  empty answer broke the fence once. So no such provider may reach a compile task, a compilation or a task container.

## Writes and trust

A write changes a machine, and trust decides which machine answers. A change to either needs an issue and a decision before
the code, its own section in the spec, a test for every rule it touches, and a description in the pull request of what can now
be sent, to whom, and what happens when it fails. Expect a slower review than for anything else. The spec's
["Writes"](docs/spec.md#writes) and ["Security model"](docs/spec.md#security-model) have the whole design.

What a write is:

- poctos is read-only but for two writes, reboot and shutdown of one machine. Any other write needs a section of its own in
  the spec first.
- A write goes only through `SendMachineWrite`: inside a write window that a fresh authentication opened, after a
  confirmation, checked again right before it leaves, and logged before and after the call.
- No key starts, confirms or shortens a write or a removal, opens the write window or passes the lock.
- **One write at a time for one machine.** `MachineHolds` is the only owner of that rule and stays one instance
  (`@SingleIn`, `WriteAuthorityWiringTest`). `SendMachineWrite` claims the machine right before the "started" row; a screen only
  shows it. `SameMachine` says which rows and registrations name one machine, and `ActionLog.sq` says the same in SQL: change
  both together. Only "back" ends the hold of an accepted write early, never "off", and `MachineHolds.AT_MOST` ends it at the
  latest. There is no way past it. For a control plane node the judgement of etcd, the claim and the "started" row are one
  `EtcdTurn` per CA.

The fence around the writes, so that no other code can send one:

- **One channel.** Only `data-talos-writes` declares talos-kmp's writes artifact and opts in to its marker `TalosWriteApi`.
  Every send checks that the window of the app's graph issued the ticket, takes the ticket once, and builds the writer in
  `writerFor` alone, always with a `TicketCheck` that talos-kmp asks before every attempt: a confirmed endpoint and CA
  (`SERVER_CHANGED` if not), exactly the confirmed write (`TICKET_REFUSED`), the ticket still good (`LAPSED`). Metro builds the
  channel once; its constructor is private, and tests use `TalosWriteChannels.forTests(window)`.
- **The compile classpath.** `checkCompileClasspaths` judges what every compilation really resolves: the writes artifact only in
  the write channel, no test output and no marker of the test fixtures in a main compilation. `data-talos` and
  `data-talos-writes` build for the JVM only, because the fence does not hold on Kotlin/Native.
- **Canaries.** `checkWriteFence` compiles the snippets in `build-logic/src/main/resources/writeFence/<module>/` and requires
  the errors that each `// expect: ID` line names. What must fail is in `data-talos`, and its twins in `data-talos-writes` must
  compile. A snippet without `// expect:` in a corpus that must fail is an error. `WriteFenceReportsTest` pins the size of each
  corpus (`SNIPPETS`) and which must fail (`MUST_FAIL`), and asks for a report of this very build from every module.
- **The channel's inside.** `WriterBytecodeTest` reads the compiled classes: one writer, in `writerFor`, with a `TicketCheck`
  built right before. The committed ABI dump (`data-talos-writes/api/`) shows that no public declaration names a type of the
  writes artifact. After a deliberate change run `updateKotlinAbi` and commit the dump.
- **Confirmations.** Only the confirmation sheet of `ui-kit` makes a `Confirmation`. The constructor of each kind carries the
  internal marker `ConfirmationMaker`; the build file of `ui-kit` opts in by a flag, and the root build file does it for test
  compilations. Never add the flag to another module or name the marker in a source. Every kind is a final class with a marked
  constructor, never a data class, whose `copy` would skip it. `TypedText.type`, which fills in the typed hostname, carries the
  same marker. `WriteGateArchitectureTest` pins the one place of each in all main code, the domain's and the sheet's file too. The
  sheet reads all it shows and confirms from one `WritePlan.Ready`. `checkConfirmationFence` compiles forgeries in
  `feature-machines`, which must fail, and their twins in `ui-kit`; `CONFIRMATION_SNIPPETS` pins both.
- **Suppressions.** Name a suppressed diagnostic only as a plain literal in upper case (`@Suppress("DEPRECATION")`). The
  compiler matches the name in any case but turns a suppressed error into an error only for the upper-case spelling. So
  `WriteGateArchitectureTest` refuses every other spelling, and any suppression of a visibility, an opt-in or a
  `DEPRECATION_ERROR` error in any case.
- **No `expect` or `actual` in main code outside `domain`**, but for `DriverLock` in `data-db`: common code calls an expected
  constructor without its marker, so an alias would make a confirmation. A new one needs a reviewed entry in
  `noMainCodeOutsideTheDomainAliasesAnExpectedClass`.
- Build files can defeat all of this, so a change to one is always reviewed by a person.

Trust and keys:

- A cluster trusts exactly the CA of its talosconfig. Never the CAs of the system or the user, never "trust anyway".
- The client certificate and its key live in the vault only: never in the database, in a log or in saved state. A talosconfig
  is never stored as a whole and never written to a `SavedStateHandle`.
- Only `ClusterStore` puts a key into the vault. It stores a cluster whole or takes the key back, and sweeps the keys without a
  cluster after every unlock. It stays one instance for the import and the sweep: with a lock each, a sweep between the two
  halves of an import deletes the key of a cluster whose row comes a moment later (`ClusterStoreWiringTest`). A new kind of
  vault entry needs a ref that `VaultRef.isClusterIdentity` does not match.
- `os:reader` is recommended. A certificate with more rights is imported only after a visible warning, and so is one with a
  role poctos does not know: never call that one read-only. A new Talos role gets its place in `Roles.kt`. The advice reads a
  role as Talos does, with the blanks around it trimmed; a write needs the exact name. Names of roles are shown through
  `roleNamesText` only.
- `EndpointAddress` is the domain's copy of talos-kmp's `TalosEndpoint.parse`: `https://host` is dialled at 443,
  `https://host:port` at its port, a plain `host` at 50000. The write fence (`ConfirmedServer`) compares these addresses, and the
  rule of the same server compares their hosts without the port. `EndpointAddressTest` holds the copy to the library: change
  both together.
- A context that signs in through Omni, names a `cluster` for Omni to route to, or signs in another way is refused at the
  import, with one reason of its own.
- Without a setting to turn it on or off: no analytics, no crash upload, no account, no relay server.

## What the app hands out and takes in

Each of these is one place in the code with a test that looks for a second one. Most are lists of words over the sources, not
proofs; a list is widened only with a case that shows the gap. The spec has the design under the name given here.

- **The clipboard** ("Clipboard"). Every copy goes through `SensitiveClipboard`. Its deferred clear runs from
  `MainActivity.onWindowFocusChanged`, never from a composition, and counts its 60 seconds on elapsed realtime. The only clear
  without a look at the clipboard (`clearUnseen`) is for a clip known to be the app's while the device is not interactive; it
  has four callers, the focus lost as the screen goes off, the screen-off broadcast, the lock and the timer. Never clear
  blindly anywhere else. The claim that a clip is the app's starts at a sensitive copy made with the focus, or at a look that
  sees the marker. It ends at a focus lost while interactive, when the app goes to the background, when the port or a look sees
  another clip, and in `forget()`. "Copied" follows `sensitiveCopyHeld` and goes with it, and a copy that Android refused
  leaves the clipboard and the earlier clear as they were and is said. `ClipboardArchitectureTest` keeps every other way to log
  or send a text out of the package.
- **The lock** ("Security model"). The lock screen asks for its prompt only once its window has the focus, or at a resume
  while the view has it, and never while the screen is off or the device's lock screen shows. A lock closes an open prompt. When
  the prompt closes, for any reason, a clear that is due is tried again, always with a look.
- **The scanner** ("QR import"). `QrScanActivity` is not exported, sets `FLAG_SECURE` itself and opens only while `scanWanted`
  holds. It ends when that falls, at its stop and at a pause with the screen off, and releases the camera at that moment.
  `deliverScan` keeps a code only while a scan waits and the app is unlocked. `QrFrameDecoder` zeroes every copy of a frame.
  `ScannerArchitectureTest` keeps the package free of any way to keep or send a frame or a code; the files it reads hold no raw
  string.
- **A picked file** ("Picked files"). `DocumentReader` reads it after the unlock, within 30 seconds, two reads at once for the
  whole app, and zeroes the text on every way out but the handover. An exception of the provider is caught in the read, as it
  would end the app.
- **pock8s** ("Open in pock8s"). `KubernetesServer.of` is the only way from a reported host and port to an address that is
  shown or sent. `AndroidPock8sApp` is the only code that starts pock8s, and checks its signer before every send. It sends one
  https address and nothing else; a change of that changes both apps. `KubernetesSpecs.kt` reads one shape of YAML and gives no
  answer for any other: a guess there is an address the app shows and sends.
- **The web** ("About and its links"). `WebLink` lists the only addresses the app can open, and `AndroidWebBrowser` is the only
  code that opens one, with nothing but the address. A new address, or a new way to the web, needs a decision first. The text of About stands in the app's
  strings, in `site/content/about.md` and `site/hugo.yaml`, and in the README; `AboutTextTest` compares them.
- The launcher is the only exported component, and `<queries>` names pock8s alone (`verifyReleaseManifest`).

## Screens, keys and screen readers

- Nothing is hidden silently: a node or a call that fails shows its failure in its own place. Status is never shown by colour
  alone; use the six states of `HealthState`. Content is never dimmed while it refreshes.
- Colours are the tokens of `PoctosColors`. The chrome is grey without a tint. Petrol (`accent`) marks the primary action, what
  is selected or switched on, the focus, the cursor and selected text, and progress, and nothing else: no state, no text action
  and no link. `PoctosColorsContrastTest` measures the pairs; a new pair is added there. The website's `tokens.css` and
  `branding/wordmark.py` repeat the values, so a change goes into all three.
- Text from a machine goes through `UntrustedText`, and what the user checks before trusting it through `WholeUntrustedText`,
  which never cuts. Other text lives in `composeResources/values/strings.xml` of its module, never in the code.
- Tablets are first class: the layout follows the window size class. Rotation, resizing and split screen keep what the user did
  (`RecreationTester`). A title and its controls go into a `ScrollAwayHeader`, so a phone held sideways keeps room.
- Keys are the list `AppKey` and nothing else. A screen offers its own with `Modifier.offersKeys`. A new key goes into
  `KeysTest`, the table of the guide and the spec ("Keys and pointer"). Every key passes `OwnPresses` first, which drops a press
  that began in another window.
- Tab reaches everything, and the focus is never lost (`FocusMemory`). A title is a `screenTitle`; a control the focus can come
  back to is a `focusPlace`, with a `key` when its tag holds a name that is saved nowhere else; a row that leaves its screen calls
  `rememberLeaving` first; a control that opens a sheet gets `focusAfter(open)`, but never the button of a write; a list with
  nothing to press gets `readByKeys`. A button whose request runs is busy, not disabled. A new screen gets its walk
  (`walkByTab`). An icon alone is an `IconAction`, and two that look alike differ in `spoken`.
- The two answers of a question go through `WayOutAndAct`, so the act never comes to stand where the way out was. What destroys
  or stops something is a `DestructiveButton` or has `pressedOnlyWhereItStood`: it takes a touch only after 300 ms at its place,
  so a test moves the clock first.
- A screen reader hears little by itself, and only through `Announcer`: each thing once, nothing at a poll without news,
  nothing with a text from a machine. The spec has the table ("What a screen reader hears by itself"). No `liveRegion` on a line
  that a refresh draws again. A row that opens something says so with `opensBeside`, never `selected`. `WholeAppSpokenTest` reads
  what Android hands to TalkBack; it needs Robolectric's native graphics.

## Tests

- Fakes of ports are written by hand; no mocking library. Common code is tested in `commonTest`, and in `jvmTest` only where a
  test needs the JVM.
- The gateway is tested against `FakeApid`, a real HTTP/2 server with TLS 1.3. `TestPki` makes every key and certificate when
  the test runs. No key and no real talosconfig is ever read, printed or committed.
- Addresses in tests and examples come from the documentation ranges (`192.0.2.0/24`, `example.org`), or from
  `192.168.10.0/24` or `10.x` where a private address is what is tested. Never use those of a real network.
- A budget is no limit in seconds, as a busy computer is two to three times slower. `Budget` counts the items a list composed
  and compares the CPU time of a big input with that of a small one.
- A test that reads files outside its module declares them as inputs of its task in the root `build.gradle.kts`
  (`repositoryFiles`, `licenceFiles`, `kotlinFiles`). Otherwise the build cache hands back an old pass.
- A regex runs on ICU on Android, not on the JDK's engine. Escape every `{`, `}` and `]` that is meant literally. Use no
  `\p{..}`, `\h`, `\R`, `\X`, class intersection, unbounded lookbehind, back reference beyond the groups, or `[:` in a class.
  `\d \w \s \b` and `(?i)` are Unicode-aware there, so a validator spells `[0-9]`. `AndroidRegexArchitectureTest` walks every
  regex by these rules and keeps `RegexDeviceTest.PATTERNS` equal to them: paste the list it prints.
- Bouncy Castle finds its algorithms by class name, so R8 needs the rules in `app-android/proguard-rules.pro`.
  `MinifiedGatewayTest` shrinks the gateway with that file and connects with it. A change of those rules, of Bouncy Castle or of
  what TLS must offer starts with a test there.

## The website

`site/` is the website with the user guide (Hugo, with a vendored theme); [site/README.md](site/README.md) has the details.
`cd site && hugo server` shows the coming release under `/next/`. `site/check-offline.sh` builds the site without network and
checks it: nothing loaded from another host, links, versions and accessibility.

Describe only what is built, as a present fact: no "since 0.x", no advice after an update from 0.x. The website starts with
1.0.0. `site/content` is the coming release; `site/versions/vX.Y/content` is what a released version says, and changes only to
correct that version's guide.

## Style

- Kotlin official style, lines of at most 140 characters, trailing commas, no wildcard imports: ktlint checks it, with the rules in
  `.editorconfig`. The commit that brought the old code into this form is in `.git-blame-ignore-revs`, which GitHub reads by
  itself; for your own `git blame` say `git config blame.ignoreRevsFile .git-blame-ignore-revs`.
- KDoc says why, not what. No comment repeats the code. Give the reason, not the number of a task.
- Comments and documents are plain, short English and say what is true today. What was not tried is called not tried.
- Names are lowercase: poctos, pock8s, talos-kmp.
