# Releasing poctos

A release is a signed `v<version>` tag in this repository and a GitHub Release with the signed APK, which Obtainium can
follow. The maintainer builds, signs and publishes the APK on their own computer ("Build and publish"). No workflow signs or
publishes one, and the signing key is not on GitHub. `.github/workflows/verify-release.yml`, started by hand, builds a tag
again and compares the result with the published APK. Nothing is published to a store.

F-Droid is not part of 1.0: it follows once the repository is public, and then carries the same signature as the GitHub
releases, through reproducible builds (`docs/ROADMAP.md`, "Distribution and signing"). Google Play is not part of 1.0. If
it follows later, it gets its own key, Play App Signing with a key that Google generates plus a separate upload key; the
release key below is never uploaded to Google.

A fork signs with a key of its own and has to change the application id, the certificate in
`verify-release.yml`, `SECURITY.md` and this document, and the name.

talos-kmp has its own versions. Every release is built against the talos-kmp tag named in `.github/talos-kmp-ref`
(for 0.1.0: `v0.1.1`, for 0.1.1: `v0.2.0`, for 0.2.0 and 0.3.0: `v0.3.1`, for 0.5.0: `v0.4.0`, for 0.5.1: `v0.4.1`, for
0.6.0: `v0.4.2`, for 0.7.0 and 0.8.0: `v0.7.0`, for 0.8.1: `v0.8.0`), never against a branch.

## The release key

It is an EC P-384 key in a PKCS12 keystore, alias `poctos`; one password protects the store and the key. It is poctos's own,
not pock8s's. Its certificate's SHA-256 is

```
2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57
```

The build has no place of its own to look for a key. Each setting is a Gradle property (`-P` or
`~/.gradle/gradle.properties`) or an environment variable of the same name:

| Setting | Meaning |
| --- | --- |
| `POCTOS_RELEASE_KEYSTORE` | The path of the keystore, outside the repository. Needed to sign |
| `POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE` | A file with the password; without this setting the keystore's path plus `.password` |
| `POCTOS_RELEASE_KEYSTORE_PASSWORD` | The password itself; wins over the file. Prefer the file: a value on the command line ends up in the shell history and the process list |
| `POCTOS_RELEASE_KEY_ALIAS` | The alias; `poctos` without this setting |

What the build does with them (`ReleaseSigning` in `build-logic`, wired in `app-android/build.gradle.kts`):

- **Only `releaseApk` signs.** An invocation signs when its command line names the task `releaseApk` or
  `:app-android:releaseApk`, in full. The release APK is then signed with APK Signature Scheme v2 and v3. v1 (JAR
  signing) is off, because every Android version since 7 verifies v2 or v3 instead and minSdk is 30; v4 is off, it
  only serves incremental installs from a computer. The build goes by the words of the command line, and a word can
  name the task without running it, as in `help --task releaseApk`. So it also looks at the tasks it is about to
  run: with the key read and `:app-android:releaseApk` not among them it stops before the first task, with "Only
  the task releaseApk signs". On the machine with the key that includes `help --task releaseApk` itself.
- **Every other invocation** (`build`, `check`, `assemble`, `assembleRelease`) builds the unsigned APK,
  `app-android-release-unsigned.apk`, and reads neither the settings nor the key files: on the machine that holds
  the key as in `ci.yml` and for every contributor. A build of some working tree never leaves an APK with the
  release signature behind. An abbreviated task name such as `relApk` does not count either: Gradle runs
  `releaseApk`, and its `requireReleaseKey` fails.
- **`releaseApk` without any setting:** `requireReleaseKey` fails with the reason.
- **`releaseApk` with a setting that cannot sign** (a missing keystore, no password, a password file that is empty
  or cannot be read): `packageRelease` fails in `checkReleaseSigning` with the reason and the path. The build never
  falls back to an unsigned APK when signing was asked for.

`releaseApk` copies the signed APK to `app-android/build/outputs/release/poctos-<version>.apk` and writes
`poctos-<version>.apk.sha256` beside it, and the list of what the app is built from, `poctos-<version>.cdx.json` ("The SBOM"). It
runs `verifyReleaseManifest` first.

The password is read at configuration time of an invocation that names `releaseApk`, and handed to the Android
Gradle plugin. It is never printed, never put into `BuildConfig` or resources, and `ReleaseSigning.Key.toString()`
leaves it out. After a signed build of 0.1.0 it was found nowhere in `build/`, `.gradle/` or the build log. The
configuration cache is off in this repository; if it is ever turned on, Gradle keeps the password in its encrypted
cache under `.gradle/configuration-cache`. Keystores and password files are git-ignored (`*.jks`, `*.keystore`,
`*.p12`, `*.pfx`, `*.password`) as a second line; they belong outside the repository anyway.

### Backup

Losing the key means no update can ever be installed over an existing installation: every user would have to
uninstall, which deletes the vault and all imported clusters. A leaked key lets anyone ship an "update".

- The maintainer keeps a backup of the keystore and its password apart from the working copy. Never put either into a
  cloud drive, a repository, a chat or a secret of a workflow.
- After restoring or copying the key, check it: `keytool -list -v -storetype PKCS12 -keystore <keystore>
  -storepass:file <password file>` must show the alias `poctos` and the certificate SHA-256 above.
- If the key is ever leaked, stop releasing with it and rotate it with `apksigner rotate`: the
  signing lineage that the v3 scheme carries lets installed apps accept updates signed with the new key. A lost key
  cannot be recovered or rotated.

## The one secret

The workflows know one secret (Settings, Secrets and variables, Actions), and only while talos-kmp is private:
`TALOS_KMP_DEPLOY_KEY`, the private half of a read-only deploy key of johnnycube/talos-kmp. `ci.yml` and
`verify-release.yml` check the library out with it. A pull request from a fork does not get it ("CI").

```
ssh-keygen -t ed25519 -N "" -C "poctos CI, read-only" -f talos-kmp-deploy
gh repo deploy-key add talos-kmp-deploy.pub --repo johnnycube/talos-kmp --title "poctos CI (read-only)"
gh secret set TALOS_KMP_DEPLOY_KEY --repo johnnycube/poctos < talos-kmp-deploy
shred -u talos-kmp-deploy talos-kmp-deploy.pub
```

`gh repo deploy-key add` creates a read-only key unless `--allow-write` is given; do not give it.

## Release steps

1. **Prepare.** On `main`: `versionName` and `versionCode` in `app-android/build.gradle.kts` are the new version
   (see "Versions"), `docs/releases/v<version>.md` holds the release notes, `README.md` says what the release contains, and `.github/talos-kmp-ref` names the talos-kmp tag the app was tested
   against.

   From 1.0.0 on, a new minor or major version also needs its guide on the website, in the same commit: see "The
   website" below. A 0.x release needs nothing there.

2. **talos-kmp.** If the release needs a talos-kmp change, release talos-kmp first (bump its `version` in
   `build.gradle.kts`, push a signed `v<version>` tag there), put the tag into `.github/talos-kmp-ref` and its version into
   `gradle/libs.versions.toml`, delete `.github/talos-kmp-dev-ref` if there is one, and check the
   build against it: `git -C ../talos-kmp tag -v v0.1.1` and a local `./gradlew build` with `../talos-kmp` checked
   out at the tag. CI builds against the same tag.

3. **Run the minified check** on an emulator, for every tag (see "The minified check"), with `../talos-kmp` checked
   out at the tag in `.github/talos-kmp-ref`: the walk counts for the library the release is built against.

4. **Push `main`** and wait until CI is green on the release commit (`gh run watch`).

5. **Check the commit, then tag it,** signed, and push the tag. `tools/check-release.py` reads the commit, not the working
   tree. It refuses a tag that exists, missing notes, a `versionName` that is not the tag's, a `versionCode` that is not
   higher than that of every earlier tag, a `../talos-kmp` that does not stand at the tag in `.github/talos-kmp-ref`, another
   library version in `gradle/libs.versions.toml`, and a `.github/talos-kmp-dev-ref`.
   It compares with the tags of this clone, so fetch them first:

   ```
   git fetch --tags && tools/check-release.py v0.1.0 &&
   git tag -s v0.1.0 -m "poctos 0.1.0"
   git tag -v v0.1.0
   git push origin v0.1.0
   ```

6. **Build and publish** on your own computer, see below.

7. **Check the published release:** download the APK, run the commands of "Verify" below, and check it on a phone
   ("Check a release on a phone"). Then let GitHub build it once more: `gh workflow run verify-release.yml -f tag=v0.1.0`,
   see "What the workflow compares".

A fix in the code needs a new version; a tag is never moved.

### Build and publish

With both repositories checked out side by side, the Temurin of `mise.toml` (`mise install java`; another JDK may give an APK
nobody else can match, see "Reproduce a release"), the Android SDK (platform 37.2, build tools 37.0.0) and `POCTOS_RELEASE_KEYSTORE`
set:

```
git checkout --detach v0.1.0
git -C ../talos-kmp checkout --detach "$(cat .github/talos-kmp-ref)"
./gradlew clean build :app-android:releaseApk
cd app-android/build/outputs/release    # then run the commands of "Verify"
gh release create v0.1.0 --repo johnnycube/poctos --title "poctos 0.1.0" --verify-tag \
  --notes-file ../../../../docs/releases/v0.1.0.md poctos-0.1.0.apk poctos-0.1.0.apk.sha256 poctos-0.1.0.cdx.json
```

The release is neither a draft nor a prerelease, because Obtainium skips prereleases by default, and its APK is the only
`.apk` in it. `releaseApk` fails without the key. The `build` of this command signs too, because the command names `releaseApk`;
`./gradlew build` alone would not.

### The SBOM

`poctos-<version>.cdx.json` lists in CycloneDX what the release APK is built from: every library with its version, the checksum of
its file and its licence, the talos-kmp it was built with, the fonts and the Talos protocol definitions. Scanners read it, and so does
the workflow "Vulnerabilities". `./gradlew writeSbom` writes it, the same for the same source. It comes from the classpath Gradle
resolved, and the licences from the index of the licences screen, so there is no second list to keep. R8 leaves out code that nothing
calls, so little of a library may be left in the APK.

The native libraries contain code of other projects, which no POM names: SQLite, LibTomCrypt and LLVM's libunwind and libc++abi
in SQLCipher's, libyuv in CameraX's.
`NativeParts` in build-logic lists them, and they are components inside their library, SQLite and LibTomCrypt with version and CPE.
CameraX does not say which libyuv it has, and the binary does not either, so that one has no version.

The workflow "Vulnerabilities" scans the list twice. OSV-Scanner covers the libraries from Maven and has no data for these five.
Grype goes by CPE and so covers SQLite and LibTomCrypt; a fix comes with a new SQLCipher. **No scan covers libyuv**, as its version is
not known, nor libunwind and libc++abi. Before a release, read <https://www.sqlite.org/cves.html> too: what SQLite's authors say of a CVE is often more exact.

Two checks of every build hold it: `verifyLicenceIndex` (each library is on the licences screen, and its own POM names that licence)
and `verifySbom` (each library that names itself in the APK, as AndroidX does, is in the list with that version). `verifySbom` also
reads the versions of SQLite and LibTomCrypt from every `libsqlcipher.so` of the APK, and fails for a native library that nobody has
looked into. Releases up to 0.8.0 have no such file.

libunwind and libc++abi come with the compiler, clang 14.0.7: the library has no symbols for them, but their own error messages
("libunwind: ...", "__cxa_guard_acquire detected recursive initialization") on all four processors, and the compiler's version in its
section `.comment`. `verifySbom` looks for these texts in every native library; no other has them. Their licence, Apache-2.0 WITH
LLVM-exception, asks for no notice for what a compiler put into a compiled program, so the licences screen names them without a text
of their own.

### What can be attested

A build provenance, as GitHub attests it, says that a workflow built a file. No workflow builds the published APK: the maintainer does,
on their own computer, so there is no such attestation, and none may be made for it. What there is instead:

- the signed tag and the signed commits say which source a release is;
- the signature of the APK says that the holder of the release key published it;
- anybody can build the unsigned APK from the tag and compare ("Reproduce a release"). `verify-release.yml` does it on a computer of
  GitHub's, and its run shows with log and commit that the published APK holds what this source gives.

The last one says more about the content than a provenance would: that comes from the machine that built, this from one that did not.

### What the workflow compares

`.github/workflows/verify-release.yml` is started by hand with the name of a tag. It checks out poctos at the tag and talos-kmp
at the tag named in `.github/talos-kmp-ref`, and builds the unsigned APK with the JDK of the tag's `mise.toml` and without any cache. If there is a
GitHub Release for the tag, it downloads its APK, checks the checksum and that the release key alone signed it, and compares
the two with `tools/compare-apks.py`, and then the published SBOM with the one it writes; the run fails if they differ, and the result
stands in its summary. If there is none yet,
the summary says so. It has read permission only, signs nothing and publishes nothing. It runs no test: that is `ci.yml`.
It has not run on GitHub yet. A release that was not built with Temurin, such as 0.6.0, will differ ("Reproduce a release").

### Verify

With `$ANDROID_HOME/build-tools/37.0.0/` on the path:

```
sha256sum -c poctos-0.1.0.apk.sha256
apksigner verify --verbose --print-certs poctos-0.1.0.apk
apksigner verify --verbose --min-sdk-version 24 poctos-0.1.0.apk
aapt2 dump badging poctos-0.1.0.apk | head -1
```

- `apksigner`: "Verifies", v1 false, v3 true, one signer, and the signer's "certificate SHA-256 digest" equal to the
  fingerprint above (apksigner prints it in lower case without colons:
  `2e5bd25faf2c3e41106e89e50caa96c3ecd9f5b34aa7bf056cf32d9b82d4e357`). The first command reports v2 as false because
  it only checks what Android 11 and newer read, and they read v3; the second one, for older platforms, shows that
  the v2 signature is there and valid.
- `aapt2`: `package: name='io.github.johnnycube.poctos' versionCode='1' versionName='0.1.0'`.
- The emulator is not enough for the release APK: release builds refuse its software-only Keystore, so the app stops
  at the lock screen there. "The minified check" runs the same code on an emulator; "Check a release on a phone" is
  the part only a real device can answer.

### Reproduce a release

Anyone can build the APK of a release from its source and compare it with the published one, byte for byte, all but the
signature. The build needs no key. What it needs:

| What | Version | Pinned in |
| --- | --- | --- |
| JDK | Eclipse Temurin 27.0.1.1+4 | `mise.toml`, with its checksum in `mise.lock`; CI takes the same |
| Android SDK | platform `android-37.2`, build tools `37.0.0` | `gradle/libs.versions.toml` |
| Gradle, plugins, libraries | as the source says | the wrapper's checksum and `gradle/verification-metadata.xml` |
| talos-kmp | the tag in `.github/talos-kmp-ref`, checked out beside poctos | the tagged commit of poctos |

```
V=1.0.0
git clone --branch "v$V" https://github.com/johnnycube/poctos
git clone --branch "$(cat poctos/.github/talos-kmp-ref)" https://github.com/johnnycube/talos-kmp
cd poctos
./gradlew --no-build-cache :app-android:assembleRelease
tools/compare-apks.py "<the downloaded>/poctos-$V.apk" .
```

Both repositories must be open to you, and they are private until 1.0. The last line must print
`IDENTICAL apart from the signature`. `tools/compare-apks.py` (Python 3, nothing else) takes two APKs, or a checkout
with one release APK built in it, and otherwise names each file that differs: in content, compression, time, mode,
order or alignment. It leaves out the signing block, the zeros that align it and the offset it moves, and refuses a
signing block that holds anything but signatures. It does not check who signed: that is `apksigner verify` under
"Verify". Compare the unsigned APK as the build wrote it: `apksigner sign` aligns every file anew.

**0.6.0** holds a file that a build from a clone does not match, `META-INF/version-control-info.textproto`. The Android
Gradle plugin wrote the commit into it, or one of two errors when it found no `.git` folder: 0.6.0 was built in a git
worktree. Later releases leave it out. The releases before 0.6.0 were not compared.

**What depends on the machine:**

- **The JDK's zlib.** The Android Gradle plugin compresses with the zlib of the JDK that runs Gradle: 58 files
  (the app's assets, Java resources) and the two baseline profiles, which hold compressed data. Temurin has the classic
  zlib; Homebrew's JDK uses zlib-ng, which packs the same bytes differently. An APK built with the one is not
  identical to an APK built with the other, though every file unpacks to the same content. So build a release with
  Temurin ("Build and publish"). 0.6.0 is not: it was matched with Homebrew's 27.0.1.1.
- **The Android SDK packages:** Gradle checks `aapt2` and R8, which come from Maven, but not the platform and the build
  tools.
- **An installed NDK.** With one, the plugin strips the native libraries; without one it packs them as they are. The
  libraries come stripped, so LLVM's strip changed none of them.

The folder, the user, the home, the time zone, the language, the umask, the number of processors and the time of the
build made no difference in the run below.

Last run: 16 December 2026, on the code after 0.6.0 with talos-kmp `v0.5.0`. Two builds of `assembleRelease` without
the build cache, each from empty outputs, on one Linux machine with Homebrew's JDK 27.0.1.1, gave the same unsigned APK,
bit for bit. The second one had another folder and path length, user, home, Gradle home and SDK path, the time zone
Pacific/Kiritimati, the language Turkish, umask 077, two processors instead of three and no parallel projects. A third
build with Temurin 25 differed in the 58 files and the two profiles above, only in how they are compressed. A
fourth with a strip tool in the place of the NDK's (LLVM 22, not the NDK's own) was the same bit for bit. The tag
v0.6.0, rebuilt the second way with Homebrew's JDK and a `.git` file as in a worktree, is identical to the published
0.6.0 apart from the signature. Not done yet: Temurin 27, another machine, and a run of
`verify-release.yml`.

### The minified check

R8 removes what the code does not call, and Bouncy Castle finds its algorithms by class name, which R8 cannot see.
A keep rule that is missing shows only at run time: as a crash, or as a TLS handshake that offers less. Two checks
cover that before a release.

**In every build.** `MinifiedGatewayTest` (`./gradlew :data-talos:jvmTest`) shrinks the gateway with R8 and
`app-android/proguard-rules.pro` and runs it on the JVM against the fake apid: Ed25519, ECDSA P-256, P-384 and P-521
and RSA identities; clusters whose CA, server and client keys are all ECDSA P-256, P-384 or P-521 or all RSA, signed
as siderolabs/crypto signs Talos's certificates (RSA with SHA-512), and RSA CAs that sign with SHA-256 and SHA-384;
AES-128-GCM, AES-256-GCM and ChaCha20-Poly1305; the X25519MLKEM768, X25519 and P-256 key exchanges; every connection
in TLS 1.3, and the import of every talosconfig without an issue. It refuses a server of another CA, an expired server
certificate and a certificate for another address, and the shrunk gateway must fail there with the same failure and
the same causes as the gateway before R8. It also asks for what Bouncy Castle would replace without a word, asks
Bouncy Castle alone for every certificate signature the app supports (a certificate verifies itself with the
platform's code when Bouncy Castle lacks the algorithm, so only the import would notice), and compares the
ClientHello before and after R8. A rule that is too narrow fails there with the missing
class or algorithm. The rules name single classes, no patterns, and each has a case that fails without it. It runs on
the JVM, not on Android.

**On an emulator, before a release.** The build type `minified` is the release build for an emulator: the same
sources, R8 run and rules, but its own application id (`io.github.johnnycube.poctos.minified`, "poctos minified" in
the launcher), the debug signature, and `android:debuggable`, so the vault accepts the emulator's software Keystore
and says so on the lock screen. `verifyMinifiedIsRelease` builds both APKs and fails unless the minified one holds
the files of the release APK byte for byte: dex, native libraries, resource files and assets; all but the manifest,
the resource table with the app's name, and the signature. For those two it checks their source instead:
`app-android/src/minified` may hold its manifest with the debuggable flag and `res/values/strings.xml` with the
app's name, and nothing else; `app-android/src/release` may hold nothing outside `src/release/kotlin`, the code the
minified build compiles as well, since a manifest or a resource there would reach the release APK alone. It is part
of `./gradlew build`, and no minified APK is assembled without it. It has no demo clusters, so it needs a throwaway
cluster (`CONTRIBUTING.md`, "Live tests": the docker cluster and its `os:reader` talosconfig).

```
./gradlew :app-android:verifyMinifiedIsRelease
adb install -r app-android/build/outputs/apk/minified/app-android-minified.apk
adb push $D/reader /sdcard/Download/reader-talosconfig.yaml
adb logcat -c
```

In the app: unlock, **Add cluster**, **Open file**, review (role `os:reader`, the CA fingerprint), import,
**Grant access** to the local network, wait for the members, open the control plane machine and scroll to etcd.
Every part must show data, not a failure. Then:

```
adb logcat -d | grep -E 'FATAL EXCEPTION|ClassNotFoundException|NoClassDefFoundError|NoSuchAlgorithmException|NoSuchProviderException'
adb uninstall io.github.johnnycube.poctos.minified
adb shell rm /sdcard/Download/reader-talosconfig.yaml
```

The `grep` must print nothing. Destroy the cluster and its directory afterwards.

Last run: 20 December 2026, for 0.8.1, the short walk on commit 3a8b3f49. It was built against talos-kmp 6414240, whose shipped code
differs from `v0.8.0`, with which 0.8.1 is built, in the name of one variable. After it came only the list and the licences screen's
words on two libraries of LLVM, and the version. `verifyMinifiedIsRelease` passed, executed, not restored from the cache. API 37
emulator, Talos v1.14.7 in docker with one control plane and one worker. Installed over 0.8.0 with an `os:reader` and an `os:admin`
import: one prompt, both were still there and loaded. A cluster stored with one usable endpoint and one that is no address connected
and named the other; one with none said so, and the import refused both. With Guava 33.7.2 the scanner read the talosconfig from the
emulator's camera, refused a foreign code, asked again after a refused permission, and was opened five times in a row and turned; each
time Android's log shows the camera released. All 34 licence entries opened. Members, the control plane machine with etcd, and a
service log and the kernel log loaded and followed, also after a lock. Seven wrong or empty names sent nothing, and one confirmed
reboot was one write in the node's log. **Reset vault** left no cluster, and a new import worked. The `grep` found only crashes of the
test tool; the app's log held no address, host name or certificate. Not run: shutdown, TalkBack, turns while typing, process death and
Talos 1.15.

The full walk before it: 20 December 2026, for 0.8.0, built against talos-kmp `v0.7.0`. `verifyMinifiedIsRelease` passed, executed, not restored
from the cache. API 37 emulator, Talos v1.14.7 in docker with one control plane and one worker. The full walk ran on commit
b6fc65a8, a shorter one on d65fbb10, installed over it, and the turns of the device on a24d1f90; the release adds only texts to
that. On b6fc65a8: installed over 0.7.0 with an `os:reader` and an `os:admin` import, one prompt, both were still there and
loaded. Members with the cluster health, the control plane machine with etcd, and a service log and the kernel log loaded and
followed, also after a lock with the log open. The QR import read the talosconfig from the emulator's camera, which was given a
picture. A reboot and a shutdown of the worker were confirmed by typing the hostname: one write each, counted in the node's log
and refused, as Talos does in docker. Seven wrong, partial, longer or empty names sent nothing, nor did the death of the process
with the sheet open. With TalkBack the member list and the sheet were read, and the age of the answers was not said by itself in
100 seconds. On d65fbb10: the clusters loaded after the update, the kernel log followed through a lock, one reboot was one write,
a wrong name sent nothing, and a cluster was removed. A talosconfig with two addresses in one entry of `nodes` was refused with
the entry named, and a cluster stored with one by 0.7.0, which crashed there, opened with a warning. A worker with a comma in its
hostname was listed and opened. After the screen lock was removed, **Reset vault** left no cluster, and a new import worked. On
a24d1f90: in 7 of 7 turns with a half-typed hostname the keyboard, the cursor and the text stayed, and a reboot confirmed after a
turn was one write. The start screen was looked at in light and dark on an earlier build with the same theme. The `grep` found no
crash of 0.8.0, only those of the test tool and the one of 0.7.0 above. The app's log held six of Bouncy Castle's
`internal_error(80)` alerts with `SocketException: Software caused connection abort`, and no address, host name or certificate.
Not run this time: Talos 1.15, a machine with an empty hostname or no usable address, removing a cluster while its write is
followed, and TalkBack after the last change.

The same walk was done for every release since 0.1.1. What the earlier ones showed beside that: a copy made in another app is
left alone, a QR code that holds no talosconfig is refused, and each lock by screen off, also right after a tap on Refresh and
with the scanner open, is followed by one prompt and the screens load again. Lines of libraries that are expected in the log:
Bouncy Castle's `String security property [jdk.tls.disabledAlgorithms] defaulted to: ...` at the first connection, and its
`internal_error(80)` alert with `SocketException: Software caused connection abort` when Android destroys the app's sockets
behind an open log. Neither names an address, a host or a certificate.

### Check a release on a phone

What no emulator shows: the signed APK with the vault key in secure hardware. A release build refuses a software
Keystore, so an unlock that works there proves a hardware-backed key only indirectly, and it does not say whether
the key sits in the TEE or in StrongBox. Best on a phone that has the previous release with a cluster in it. With
the phone on USB debugging and `$ANDROID_HOME/build-tools/37.0.0/` on the path:

1. Download, verify and install. Each line runs only if the one before it succeeded, so a wrong checksum or another
   signer never reaches the phone; `INSTALLED` must be printed. Over the previous release this is an update that
   keeps the clusters. A debug build has another signature and must be uninstalled first, which deletes its vault.

   ```
   V=0.2.0
   CERT=2e5bd25faf2c3e41106e89e50caa96c3ecd9f5b34aa7bf056cf32d9b82d4e357
   gh release download "v$V" --repo johnnycube/poctos --dir poctos-release && cd poctos-release &&
     sha256sum -c "poctos-$V.apk.sha256" &&
     test "$(apksigner verify --print-certs "poctos-$V.apk" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)" = "$CERT" &&
     adb install -r "poctos-$V.apk" && echo INSTALLED
   ```

   For an APK that was installed on the phone itself (browser, Obtainium), check the installed file instead; `OK`
   must be printed:

   ```
   adb pull "$(adb shell pm path io.github.johnnycube.poctos | sed 's/^package://' | tr -d '\r')" installed.apk &&
     test "$(apksigner verify --print-certs installed.apk | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)" = "$CERT" &&
     echo OK
   ```

2. What is installed: the first command must print `versionName=` with the version and no line with `DEBUGGABLE`.

   ```
   adb shell dumpsys package io.github.johnnycube.poctos | grep -E 'versionName|DEBUGGABLE'
   adb logcat -c
   ```

3. Open poctos. The lock screen must not show the note about a vault key in software. Unlock with the fingerprint.
   After an update the clusters of the previous release are still there and their machines load: the vault came
   through. Lock the phone, unlock it, and unlock poctos with the PIN this time.
4. Import a new `os:reader` talosconfig of a test cluster the phone can reach, valid for a day. Keep
   `--talosconfig`: without it talosctl takes `$TALOSCONFIG` and then `~/.talos/config` with its current context,
   which may be another cluster. Keep `--roles` and `--crt-ttl` too: the defaults are `os:admin` and one year
   (`8760h`). The second command prints the CA fingerprint as the review shows it:

   ```
   talosctl --talosconfig <admin talosconfig of the test cluster> config new reader-talosconfig \
     --roles os:reader --crt-ttl 24h
   awk '$1 == "ca:" { print $2; exit }' reader-talosconfig | base64 -d | openssl x509 -noout -fingerprint -sha256 |
     cut -d= -f2 | tr -d : | tr A-F a-f | fold -w4 | paste -sd' ' -
   adb push reader-talosconfig /sdcard/Download/ && rm reader-talosconfig
   ```

   In the app: **Add cluster**, **Open file**. The review must show the role `os:reader`, the key type `Ed25519`
   and that fingerprint. After the import: `adb shell rm /sdcard/Download/reader-talosconfig`.

   Once more with a test cluster made with Talos 1.15 or newer (`talosctl` of that version; its keys are ECDSA on
   P-384), and this one by **Scan a QR code**: the review must show the key type `ECDSA`, and step 5 must work with it.
   Its code is larger (version 36). Note the distance and the seconds it took to read.
5. On Android 17 **Grant access** to the local network. The member list must show every machine with its status;
   open a control plane machine and check status, version, memory and load, services and etcd; open a worker.
6. A second connection: turn the screen off and on. The app is locked, which closed the connection; after the
   unlock the screen loads again. Then look at what poctos logged around the lock:

   ```
   adb logcat -d --pid "$(adb shell pidof io.github.johnnycube.poctos | tr -d '\r')"
   ```

   Since talos-kmp v0.2.0 a closed client ends its connections cleanly, so Bouncy Castle's
   warning of a closed socket, "raised fatal(2) internal_error(80) alert: Failed to read record", with
   `SocketException: Socket closed`, should not appear; the emulator walk of 0.1.1 saw none. Note whether it is
   there. A lock cancels the requests in flight on the main thread, so OkHttp's cancel handlers run
   there: note any `StrictMode` line and any `NetworkOnMainThreadException`, and lock while a machine is loading at
   least once. Note every other line that comes from a library of the app (Bouncy Castle, OkHttp, gRPC), and any line
   that holds an address, a hostname or a part of a certificate.
7. Reboot the phone, unlock it, open poctos and unlock: the clusters are there and a machine loads.
8. `adb logcat -d | grep -E 'FATAL EXCEPTION|AndroidRuntime'` must print nothing. poctos has no log calls of its
   own, but its libraries have (step 6). When something fails, save everything and read it before sharing it, since
   it holds lines of other apps too: `adb logcat -d > poctos-logcat.txt`. Note the Android version, the device and
   the step that failed.
9. Remove the test cluster in the app; its certificate ends after a day anyway.

Last run, not all of it: 16 December 2026, 0.6.0 as published, on a current flagship with Android 17. The update over the
version before kept the clusters, and poctos unlocked with the fingerprint and with the PIN. The links of About opened in the
browser. The QR code of a cluster made with Talos 1.15 was read. A cold start came up 20 times out of 20, in 501 ms at the
median and 542 ms at the worst. The other steps were not run as a checklist. Not tried on a phone yet: **Open in pock8s**, a
hardware keyboard, TalkBack, and a mid-range phone of 2024.

## The website

<https://poctos.johanneskueber.com> covers poctos from 1.0.0 on. A workflow of its own, `.gitea/workflows/deploy.yml`, builds
and deploys it on a Gitea server that mirrors this repository; GitHub ignores that folder and has no part in it. `site/README.md`, "Versions", has the details.

**A 0.x release changes nothing on the website.** The workflow runs on its tag and checks `site/content` as 1.0.0 would
publish it, so a mistake there shows now, but it deploys nothing, and the host keeps what was deployed last. Started by
hand before 1.0.0 is cut, the workflow stops with "versions/versions.json lists no version": there is no released guide
to deploy. Never start it by hand from the tag v0.5.1 or an older one: their workflow has no such check and would
deploy the old website, also over the one of 1.0.0. `docs/releases/v<version>.md` is needed as for every release, for the
GitHub release; the website gives the notes of 0.x no page.

**A prerelease tag changes nothing either.** On a tag with a hyphen, such as `v1.0.0-rc1` or `v1.1.0-rc1`, the workflow
checks and deploys nothing, and started by hand on such a tag it stops in `versions.py labels`. A prerelease is never cut,
never the version the website shows, and its notes get no page. `tools/check-release.py` refuses such a tag, so there
is no GitHub release for it.

**1.0.0 starts it.** Everything here belongs into the release commit, before the tag, in this order. `cut` publishes
`site/content` as it is, and after it a correction must be made twice, in `site/content` and in `site/versions/v1.0/content`:

1. Write `docs/releases/v1.0.0.md`. It is the website's first release page, so it says what poctos 1.0.0 does and nothing of
   0.x. The home page links to it, and `site/check-offline.sh` fails after the cut without it.
2. Change what is said of a private repository; the list is below.
3. Read `site/content` for what else stops being true, above all `docs/not-yet.md` ("What was tested, and how"),
   `docs/roadmap.md` (the Talos versions and their date), `accessibility.md` and the rows of `_index.md`:

   ```
   grep -rnE '[Nn]ot yet|not been tried|\b0\.[0-9]|\b1\.0|[Pp]lanned|2026' site/content
   ```

4. Cut, remove the preview's layouts of the time before 1.0.0, check, and add everything:

   ```
   site/shared/versions.py cut 1.0.0
   git rm -r site/unreleased
   A11Y=require site/check-offline.sh
   git add site docs/releases/v1.0.0.md
   ```

`cut` copies `site/content`, the guide of the coming release, to `site/versions/v1.0`, with the goldens it shows, and
makes it the version at the root of the site. Pushing the tag `v1.0.0` then deploys it and replaces everything that the
host had. The workflow refuses the tag when the cut is missing: then cut, push to `main` and start the workflow there by
hand, as a tag is never moved. Between the release commit and the tag it deploys nothing, also not by hand; `versions.py
labels` then says "there is no tag v1.0.0 yet".

The website follows the tag by itself, and its links to GitHub work only once the repository is public.

**What is said of a private repository.** It stays until 1.0.0. All of it, found with

```
grep -rnEi 'private (repo|for now)|(is|are|stay) private|private until|still private|sourcePublic|source-public|(will be|is) published|(repository|source) (is|goes|becomes) public|be open to you' \
  --exclude-dir=releases \
  site/content site/layouts site/hugo.yaml README.md SECURITY.md CONTRIBUTING.md docs .github feature-shell/src/commonMain/composeResources
```

| Where | What | On the day |
| --- | --- | --- |
| `site/hugo.yaml`, `params.sourcePublic` | `false`, with its comments | `true`: shows the `source-public` blocks, the footer's link and the source in `llms.txt` |
| `site/hugo.yaml`, `menu.main` | The GitHub entry, kept in the comment at `sourcePublic` | Restore it |
| `site/hugo.yaml`, `params.seo` | "While the source is private ... add codeRepository" | Add `codeRepository` to `software`, remove the sentence |
| `site/layouts/_partials/custom/footer.html` | "The source will be published with poctos 1.0." | Remove it. `AboutTextTest` reads this file, so run `./gradlew build` |
| `site/content/licences.md`, first paragraph | "The source will be published with poctos 1.0." | Link to the repository |
| `site/content/docs/app-licences.md`, "The licences" | "its source will be published with poctos 1.0" | The same |
| `site/content/docs/install.md`, "Obtainium" | The note that Obtainium needs a GitHub token | Remove it |
| `site/content/security.md`, "Report a vulnerability" | "The repository is private for now, so ... is not open to you", and "Once the source is public" in the `source-public` block | Remove the first; begin the second with "You can also use" |
| `site/content/_index.md`, row "Store listing" | "F-Droid follows once the repository is public", "F-Droid after the repository is public" | "F-Droid is to follow" |
| `site/content/docs/roadmap.md`, "Where to get it" | "F-Droid is to follow once the repository is public" | The same |
| `site/content/accessibility.md`, `security.md` | `source-public` blocks | Nothing: they show by themselves |
| `licences_intro` in `feature-shell`'s `strings.xml` | "The source is published with poctos 1.0." | True from that day; say it without the version if you like. Its goldens change with it |
| `README.md`, "What it does not do yet", "Build", "License" | F-Droid; "Both repositories are private until 1.0."; "The source will be published with poctos 1.0." | Change all three |
| This document | F-Droid at the top; talos-kmp's deploy key in "The one secret" and "CI"; "Both repositories must be open to you" in "Reproduce a release"; this section | Change them; the deploy key goes when talos-kmp is public |
| `docs/ROADMAP.md`, "Distribution and signing"; `docs/spec.md`, "Decided for later versions" and "Open in pock8s" (the repositories are private) | Until when the repository is private | Change them. |
| `.github/workflows/ci.yml`, `verify-release.yml` | talos-kmp's deploy key: the `ssh-key` line in both, and the step "Check whether talos-kmp can be read" in `ci.yml` | Remove them once talos-kmp is public, with the secret and the deploy key. Public first: without the key the checkout needs a public library |
| `.github/ISSUE_TEMPLATE/`, `CONTRIBUTING.md` | Nothing of a private repository; their links work from that day | Nothing |

`SECURITY.md` is written for a public repository already: GitHub's private vulnerability reporting has to be turned on in
the repository's settings for it to be true.

**When the tags are pushed to a new repository,** switch Actions off there before the first push, and on again only when all
tags are there. GitHub takes a workflow from the commit that was pushed, and the tags up to v0.6.0 hold an older workflow that
builds, signs and publishes at every `v*` tag. For the same reason a ruleset should keep `v*` tags to the maintainer: whoever
may push a tag also chooses the workflows that run for it.

**After 1.0.0,** every new minor or major version is cut the same way (`cut 1.1.0`, the check, `git add site`), with its notes
in `docs/releases/`, and the guides of the older minors stay under `/vX.Y/`. A patch release needs no cut: the website reads
its number and date from the tag, and its notes get their page from `docs/releases/`. `site/README.md`, "From 1.0.0 on", says how to
change the guide in a patch.

## Versions

`versionName` and `versionCode` are set in `app-android/build.gradle.kts`. `versionName` follows semantic versioning
and equals the tag without the `v`. `versionCode` starts at 1 for 0.1.0 and grows by one with every published
release; a code is never reused, because Android refuses to install a lower one over a higher one. A version name
can skip a number, the code does not: 0.3.0 has code 4, 0.5.0 has code 5, 0.5.1 has code 6 and
0.6.0 has code 7, 0.7.0 has code 8, 0.8.0 has code 9, 0.8.1 has code 10, and there was no 0.4.0.

## CI

`.github/workflows/ci.yml` runs `./gradlew build detektCheck` and the hooks of `.pre-commit-config.yaml` on Linux for
every push to `main`, every pull request and on
demand. It never signs: the release APK it builds is unsigned. It checks out this repository and johnnycube/talos-kmp
side by side, because the app includes the library from `../talos-kmp`. Which library that is, the repository says itself, and
`tools/library-ref.py` reads it: the tag in `.github/talos-kmp-ref`, the one a release ships with. So a pull request is judged on its
own change, and an older commit still builds. The script also checks that `talos-kmp` in `gradle/libs.versions.toml` is the version of
that tag.

While the app needs a library change that has no release yet, the file `.github/talos-kmp-dev-ref` holds the full hash of the
library's commit, and everything builds against that. `tools/check-release.py` and `verify-release.yml` refuse a commit that has the
file: release the library, put its tag into the two other places, and delete it.

A push to `main` also builds against the library's `main`, in a job of its own that may fail: it shows what the next library
release would break here, and fails no run. A manual run can name any branch, tag or commit of the library in its `talos-kmp-ref`
input. The job summary records the library commit. `verify-release.yml` builds against the tag in `.github/talos-kmp-ref` only.

A pull request from a fork gets no secret, so the build needs none. While talos-kmp is private, though, a workflow's own
token cannot read it, and `ci.yml`, `verify-release.yml` and `vulnerabilities.yml` check it out with the read-only deploy key `TALOS_KMP_DEPLOY_KEY`. Without that
secret `ci.yml` looks whether the library can be read without a key: if so it builds, and if not it stops with a message that
says why, and that the change is not at fault. Once talos-kmp is public, delete the secret, the deploy key and the `ssh-key`
lines. If Dependabot is enabled before that, add the deploy key as a Dependabot secret of the same name.

`vulnerabilities.yml` looks up what the app ships and what the build uses, on pull requests and every Wednesday (`CONTRIBUTING.md`,
"Dependencies"). `codeql.yml` reads the workflows and the scripts for faults; it starts by itself once the repository is public, since
GitHub offers it there.

The workflows run on Linux only. Their permissions are `contents: read`, but CodeQL's, which may write its results. Every action is
pinned to a commit with its release in a comment, the same pin in every workflow, checkouts do not persist credentials, and `setup-gradle` validates the wrapper jars. Gradle checks every dependency
against `gradle/verification-metadata.xml` (see `CONTRIBUTING.md`, "Dependencies"). On failure, test reports, lint reports and the
screenshot differences are uploaded as the artifact `reports-named`, or
`reports-main` for the job against the library's `main`.
