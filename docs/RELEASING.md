# Releasing poctos

A release is a signed `v<version>` tag in this repository and a GitHub Release with the signed APK, which Obtainium can
follow. The maintainer builds, signs and publishes the APK on their own computer ("Build and publish"). No workflow signs or
publishes one, and no signing key is on GitHub. `.github/workflows/verify-release.yml`, started by hand, builds a tag
again and compares the result with the published APK. Nothing is published to a store yet.

For Google Play the build makes a second file, a bundle signed with an upload key of its own ("The upload key", "Publish on Google
Play"). Google builds the APKs from it and signs them with a key that Google generates; the release key below is never uploaded to
Google. F-Droid is to follow later, and then carries the same signature as the GitHub releases, through reproducible builds
(`docs/ROADMAP.md`, "Distribution and signing"). `docs/fdroid/` holds the draft of the app's file for fdroiddata,
`fastlane/metadata/android/en-US` the listing for the stores.

A fork signs with keys of its own and has to change the application id, the certificate in `ReleaseSigning`
(`RELEASE_CERTIFICATE` in `build-logic`), `verify-release.yml`, `SECURITY.md` and this document, and the name.

talos-kmp has its own versions. Releases after 1.0.0 take it from Maven Central, at the version in
`gradle/libs.versions.toml`, and Gradle checks its files against the sums in `gradle/verification-metadata.xml`. Releases up to
1.0.0 built it from `../talos-kmp`, at the tag named in `.github/talos-kmp-ref` of their commit (for 0.1.0: `v0.1.1`, for
0.1.1: `v0.2.0`, for 0.2.0 and 0.3.0: `v0.3.1`, for 0.5.0: `v0.4.0`, for 0.5.1: `v0.4.1`, for 0.6.0: `v0.4.2`, for 0.7.0
and 0.8.0: `v0.7.0`, for 0.8.1: `v0.8.0`, for 1.0.0: `v1.0.0`).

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

- **Only `releaseApk` signs with the release key, and only an APK. Only `playBundle` signs with the upload key, and only a
  bundle** ("The upload key"). An invocation reads the release key when its command line names the task `releaseApk` or
  `:app-android:releaseApk`, in full. The release APK is then signed with APK Signature Scheme v2 and v3. v1 (JAR
  signing) is off, because every Android version since 7 verifies v2 or v3 instead and minSdk is 30; v4 is off, it
  only serves incremental installs from a computer.
- **Before the first task** the build stops, and nothing is signed, when
  - the keystore's certificate is not the one above: `releaseApk` takes no other key, the upload key included;
  - the key was read and `:app-android:releaseApk` is not among the tasks it is about to run. The build goes by the words of the
    command line, and a word can name the task without running it, as in `help --task releaseApk`. On the machine with the key
    that includes `help --task releaseApk` itself;
  - a task that makes a bundle is among them, as in `releaseApk bundleRelease`: the Android Gradle plugin would sign the bundle with
    the release key too;
  - the command line names `releaseApk` and `playBundle`: one key per build;
  - a Gradle property `android.injected.signing.*` is set, whatever the build is asked for. The plugin puts such a key in the place
    of every other. Android Studio's "Generate Signed App Bundle or APK" sets them, so it does not work here.
- **Every other invocation** (`build`, `check`, `assemble`, `assembleRelease`, `bundleRelease`) builds the unsigned APK,
  `app-android-release-unsigned.apk`, or an unsigned bundle, and reads neither the settings nor the key files: on the machine that
  holds the keys as in `ci.yml` and for every contributor. A build of some working tree never leaves a file with the
  release signature behind. An abbreviated task name such as `relApk` does not count either: Gradle runs
  `releaseApk`, and its `requireReleaseKey` fails.
- **`releaseApk` without any setting:** `requireReleaseKey` fails with the reason.
- **`releaseApk` with a setting that cannot sign** (a missing keystore, one that is no PKCS12 keystore or has no such alias, no
  password, a wrong one, a password file that is empty or cannot be read): `packageRelease` fails in `checkReleaseSigning` with the
  reason and the path. The build never falls back to an unsigned APK when signing was asked for.

An init script or a changed build file can still do anything: these rules guard against a mistake, not against whoever holds the key.
The same goes for `-x`: Gradle leaves out a check that the command line excludes, as in `releaseApk -x verifySbom`, and `releaseApk` and
`playBundle` still sign. Such a file is no release.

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

## The upload key

Google Play takes a bundle that is signed with an upload key. It shows Google who uploads and nothing else: Google checks it, builds the
APKs and signs them with the app signing key, which Google generates and keeps. No phone ever sees the upload key. It is an RSA key
(Google takes no EC key, so it could not be the release key even by mistake) in a PKCS12 keystore of its own, alias `poctos-upload`,
one password for the store and the key. The maintainer makes it once, outside the repository; keytool asks for the password:

```
keytool -genkeypair -storetype PKCS12 -keystore <keystore> -alias poctos-upload -keyalg RSA -keysize 4096 -validity 10950
```

Only `playBundle` reads it. The settings are named like those of the release key, and are Gradle properties or environment variables too:

| Setting | Meaning |
| --- | --- |
| `POCTOS_PLAY_UPLOAD_KEYSTORE` | The path of the upload keystore, outside the repository. Needed to sign |
| `POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD_FILE` | A file with the password; without this setting the keystore's path plus `.password` |
| `POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD` | The password itself, as an environment variable, only where a file is impossible. Never with `-P`: a command line stays in the process list and the shell history |
| `POCTOS_PLAY_UPLOAD_KEY_ALIAS` | The alias; `poctos-upload` without this setting |

`./gradlew :app-android:playBundle` builds the bundle and, beside it, the unsigned release APK for the checks. It runs the checks
of `releaseApk`, and `verifyBundleIsRelease`: every dex file, native library, asset, baseline profile and root file of the APK is in the
bundle, byte for byte, and no other. The manifest and the resources have another form in a bundle and are not compared. Then it
signs the bundle inside the build, with the JDK's `JarSigner`, as `app-android/build/outputs/play/poctos-<version>.aab`, and writes
`poctos-<version>.aab.sha256` beside it. The folder of the published APK, `outputs/release`, stays as it is.

It stops before the first task when the key is missing or cannot be read, is not RSA of 2048 bits or more, or is the release key; when
the command line names `releaseApk` too, or `playBundle` abbreviated or, on the machine with the key, only as a word
(`help --task playBundle`). It refuses `-Ptaloskmp.local`, as `releaseApk` does. The upload key is never handed to the Android Gradle
plugin, which would sign the APK with it as well. The task is not tracked by Gradle: the signed bundle does not enter the build cache, and neither key nor password is an input of it.
With the configuration cache turned on, Gradle discards the entry of a build with `playBundle`, so no later build signs from it. The
files it wrote until then stay under `.gradle/configuration-cache`, encrypted, and may hold the password: delete that folder afterwards.

**Backup, loss.** Keep a backup as for the release key, but losing this key harms no installation: the owner of the account asks Google in
the Play Console to reset it, and uploads go on with a new one. The same after a leak. Whoever has it also needs the Play account to upload
anything, so that account is what to guard.

## No secret

The workflows know no secret. Both repositories are public, so a workflow's own token reads everything it needs, and neither the
release key nor the upload key is on GitHub. No workflow uploads to Google Play, and there is no service account for it.

## Release steps

1. **Prepare.** On `main`: `versionName` and `versionCode` in `app-android/build.gradle.kts` are the new version
   (see "Versions"), `docs/releases/v<version>.md` holds the release notes,
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` their short form for the stores (500
   characters at most), `README.md` says what the release contains, and `gradle/libs.versions.toml` names the talos-kmp
   release the app was tested against.

   A new minor or major version also needs its guide on the website, in the same commit: see "The website" below. A patch
   release needs nothing there.

2. **talos-kmp.** If the release needs a talos-kmp change, release talos-kmp first, up to Maven Central (its
   `docs/RELEASING.md`). Then put its version into `gradle/libs.versions.toml`, write the sums of its files into
   `gradle/verification-metadata.xml` (CONTRIBUTING.md, "Dependencies") and run `./gradlew build`. Gradle takes the sums from
   what it downloaded first and checks no signature, so check them before you commit: `tools/verify-talos-kmp.py` downloads
   every talos-kmp file of that version with its `.asc` from Maven Central, and fails unless each has the sum of the metadata
   and a good signature by talos-kmp's key `F9C3E2329C2034ED0D2C4FFA398C902D77F63509` (talos-kmp's `SECURITY.md`). It needs
   gpg and fetches the key into a GnuPG home of its own. CI builds against the same
   version.

3. **Run the minified check** on an emulator, for every tag (see "The minified check"), without `-Ptaloskmp.local`: the walk
   counts for the library the release is built against.

4. **Push `main`** and wait until CI is green on the release commit (`gh run watch`).

5. **Check the commit, then tag it,** signed, and push the tag. `tools/check-release.py` reads the commit, not the working
   tree. It refuses a tag that exists, missing notes, a `versionName` that is not the tag's, a `versionCode` that is not
   higher than that of every earlier tag, a missing, too long or placeholder changelog for that `versionCode`, a listing that
   does not fit Google Play (a title over 30 characters, a short text over 80, a full text over 4000, no
   `images/featureGraphic.png` of 1024 x 500), a line of
   `app-android/build.gradle.kts` that F-Droid's build server would delete as signing (outside the `signingConfigs` block,
   see `docs/fdroid/`), a talos-kmp version in `gradle/libs.versions.toml` that is no release, and a `gradle.properties`
   that sets `taloskmp.local`. `tools/verify-talos-kmp.py` (step 2) must pass too, for every release.
   It compares with the tags of this clone, so fetch them first. If a bundle of this commit is to be tried on Google Play before
   the tag, it is uploaded only after both have passed, and the tag then goes on that same commit:

   ```
   git fetch --tags && tools/check-release.py v0.1.0 && tools/verify-talos-kmp.py &&
   git tag -s v0.1.0 -m "poctos 0.1.0"
   git tag -v v0.1.0
   git push origin v0.1.0
   ```

6. **Build and publish** on your own computer, see below.

7. **Check the published release:** download the APK, run the commands of "Verify" below, and check it on a phone
   ("Check a release on a phone"). Then let GitHub build it once more: `gh workflow run verify-release.yml -f tag=v0.1.0`,
   see "What the workflow compares".

8. **For Google Play:** "Publish on Google Play", with the same tag checked out.

A fix in the code needs a new version; a tag is never moved.

### Build and publish

With the tag checked out, the Temurin of `mise.toml` (`mise install java`; another JDK may give an APK
nobody else can match, see "Reproduce a release"), the Android SDK (platform 37.2, build tools 37.0.0) and `POCTOS_RELEASE_KEYSTORE`
set:

```
git checkout --detach v0.1.0
./gradlew clean build :app-android:releaseApk
cd app-android/build/outputs/release    # then run the commands of "Verify"
gh release create v0.1.0 --repo johnnycube/poctos --title "poctos 0.1.0" --verify-tag \
  --notes-file ../../../../docs/releases/v0.1.0.md poctos-0.1.0.apk poctos-0.1.0.apk.sha256 poctos-0.1.0.cdx.json
```

The release is neither a draft nor a prerelease, because Obtainium skips prereleases by default, and its APK is the only
`.apk` in it. `releaseApk` fails without the key. The `build` of this command signs too, because the command names `releaseApk`;
`./gradlew build` alone would not. `releaseApk` also refuses `-Ptaloskmp.local`: a release takes talos-kmp from Maven Central.

### Publish on Google Play

Google Play gets the same version from the same commit, by hand: nothing here uploads anything. After "Build and publish", with the tag
still checked out, the same JDK and `POCTOS_PLAY_UPLOAD_KEYSTORE` set. No `clean`, or the published APK is gone from the build folder:

```
./gradlew :app-android:playBundle
cd app-android/build/outputs/play
sha256sum -c poctos-1.1.0.aab.sha256
jarsigner -verify poctos-1.1.0.aab
keytool -printcert -jarfile poctos-1.1.0.aab    # the upload certificate
```

`jarsigner` must say `jar verified`. It also warns that the certificate is self-signed and that there is no timestamp; Google Play asks
for neither. Then read the bundle with bundletool
(`mise install` puts the version of `mise.toml` in place):

```
bundletool() { java -jar "$(mise where github:google/bundletool)"/bundletool-all-*.jar "$@"; }
bundletool validate --bundle poctos-1.1.0.aab
bundletool dump config --bundle poctos-1.1.0.aab | grep -i alignment       # PAGE_ALIGNMENT_16K
bundletool dump manifest --bundle poctos-1.1.0.aab | grep -i version       # versionCode and versionName of the tag
bundletool build-apks --mode=universal --bundle poctos-1.1.0.aab --output universal.apks
unzip -o universal.apks universal.apk
../../../../tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" universal.apk
rm universal.apks universal.apk
```

The last line of `compare-apks.py` must begin with `SAME CONTENT`: Google will build from the code that is on GitHub. Before GitHub has the
release, compare with the APK that was built here, and once more with the downloaded one before the bundle goes to production. Never name a
key to `build-apks`: without one it signs with the debug key of this computer, or not at all, and its APKs are for this comparison only.

Upload that bundle in the Play Console, first to the internal test, and move the same bundle to production when "Verify a Play build" and
"Check a release on a phone" are done. In the Console:

- **Automatic protection is off,** at every release. It changes the code, and then no Play build can be compared.
- **App signing:** Google generates the key. Never choose to provide a key of your own; the release key stays here.

### Verify a Play build

Google builds the APKs from the bundle and signs them, so they are never the APK of GitHub byte for byte. The code, the native libraries and
the assets are the same files, and they can be compared; the manifest and the resources cannot, as they have another form. Compare
with `tools/compare-apks.py --content`, which fails on a file that is changed, extra or missing in those three, and says what it did not compare.

**The maintainer, after the upload:** download the signed universal APK that the Console offers for the bundle, then

```
tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" <the universal APK of Google>
apksigner verify --print-certs <the universal APK of Google>
```

The certificate must be one that the Console shows as app signing key.

**On a phone** an installation from Google Play is several APKs: the base, one with the libraries of its processor, one with the pictures of its
screen. Compare all of them together:

```
mkdir play && adb shell pm path io.github.johnnycube.poctos | sed 's/^package://' | tr -d '\r' |
  while read -r apk; do adb pull "$apk" play/ < /dev/null; done
for apk in play/*.apk; do apksigner verify --print-certs "$apk" | grep 'certificate SHA-256'; done
tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" play/*.apk
```

It names the processors whose libraries are absent, since a phone gets only its own. Files in `META-INF` and other small files beside the code
are listed where they differ and fail nothing.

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

`.github/workflows/verify-release.yml` is started by hand with the name of a tag. It checks out poctos at the tag, and for a
release up to 1.0.0 talos-kmp at the tag named in `.github/talos-kmp-ref` beside it; later releases take talos-kmp from Maven
Central. It builds the unsigned APK with the JDK of the tag's `mise.toml` and without any cache. If there is a
GitHub Release for the tag, it downloads its APK, checks the checksum and that the release key alone signed it, and compares
the two with `tools/compare-apks.py`, and then the published SBOM with the one it writes; the run fails if they differ, and the result
stands in its summary. If there is none yet,
the summary says so. It has read permission only, signs nothing and publishes nothing. It runs no test: that is `ci.yml`.
Its first run on GitHub, for v0.8.1 on 21 December 2026 (run 50771942371), found the published APK signed by the release key
alone and every one of its 509 files with the same content as the rebuild. It still failed: 36 files were compressed
differently and one entry, `res/-B.png`, had another header before it. Both builds used Temurin 27.0.1.1+4, whose zlib is
its own; why 0.8.1 differed is not known. The run for v1.0.0 (run 50798185172, the same day) was IDENTICAL apart
from the signature ("Reproduce a release"). A release that was not built with Temurin, such as 0.6.0,
will differ too.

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
| talos-kmp | the version in `gradle/libs.versions.toml`, from Maven Central | `gradle/verification-metadata.xml` |

```
V=<version>
git clone --branch "v$V" https://github.com/johnnycube/poctos
cd poctos
./gradlew --no-build-cache :app-android:assembleRelease
tools/compare-apks.py "<the downloaded>/poctos-$V.apk" .
```

A release up to 1.0.0 also needs talos-kmp beside it, at the tag its `.github/talos-kmp-ref` names. Clone poctos first,
then talos-kmp, then build:

```
V=1.0.0
git clone --branch "v$V" https://github.com/johnnycube/poctos
git clone --branch "$(cat poctos/.github/talos-kmp-ref)" https://github.com/johnnycube/talos-kmp
cd poctos
./gradlew --no-build-cache :app-android:assembleRelease
tools/compare-apks.py "<the downloaded>/poctos-$V.apk" .
```

The last line must print `IDENTICAL apart from the signature`. `tools/compare-apks.py` (Python 3, nothing else) takes two APKs, or a checkout
with one release APK built in it, and otherwise names each file that differs: in content, compression, time, mode,
order or alignment. It leaves out the signing block, the zeros that align it and the offset it moves, and refuses a
signing block that holds anything but signatures. It does not check who signed: that is `apksigner verify` under
"Verify". Compare the unsigned APK as the build wrote it: `apksigner sign` aligns every file anew. An APK from Google Play is
compared in another way, see "Verify a Play build".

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
0.6.0 apart from the signature. On another machine, GitHub's, with Temurin 27 (`verify-release.yml` for v0.8.1, run
50771942371): the same content in all 509 files, but 36 compressed differently and one header that differs, so not
the same bit for bit. The same run for v1.0.0 (run 50798185172) gave IDENTICAL apart from the signature: the first
release rebuilt bit for bit on another machine. Why 0.8.1 differed, with the same JDK, is open.

F-Droid's build server, in its container image `buildserver-trixie`, built the code after 1.0.0 (21 December 2026) with
Debian's OpenJDK 25.0.5.1 as `docs/fdroid/` says, and its unsigned APK was the one Temurin 27.0.1.1+4 gave on the laptop,
bit for bit: Debian's OpenJDK uses the system's classic zlib.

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

**A build from Google Play** is checked in the same way, with other first steps: install it from the internal test, then compare what is on
the phone as in "Verify a Play build", in the place of step 1. The signature is Google's, so it installs only where no poctos from GitHub is:
Android refuses to put one over the other, and removing one deletes its clusters. Steps 2 to 9 are the same; for step 3 update from the version
before it on Google Play.

Last run, not all of it: 16 December 2026, 0.6.0 as published, on a current flagship with Android 17. The update over the
version before kept the clusters, and poctos unlocked with the fingerprint and with the PIN. The links of About opened in the
browser. The QR code of a cluster made with Talos 1.15 was read. A cold start came up 20 times out of 20, in 501 ms at the
median and 542 ms at the worst. The other steps were not run as a checklist. Not tried on a phone yet: **Open in pock8s**, a
hardware keyboard, TalkBack, and a mid-range phone of 2024. 0.8.1 runs on that phone and on a real tablet, tried by the
maintainer, not as this checklist.

## The website

<https://poctos.johanneskueber.com> covers poctos from 1.0.0 on. A workflow of its own, `.gitea/workflows/deploy.yml`, builds
and deploys it on a Gitea server that mirrors this repository; GitHub ignores that folder and has no part in it. `site/README.md`, "Versions", has the details.

**The old website must not come back.** Never start the workflow by hand from a tag before v1.0.0: up to v0.5.1 it
deploys the old website, over the one of today, and later ones have no guide to deploy. The website gives the notes of
0.x no page.

**A prerelease tag changes nothing.** On a tag with a hyphen, such as `v1.0.0-rc1` or `v1.1.0-rc1`, the workflow
checks and deploys nothing, and started by hand on such a tag it stops in `versions.py labels`. A prerelease is never cut,
never the version the website shows, and its notes get no page. `tools/check-release.py` refuses such a tag, so there
is no GitHub release for it.

**A new minor or major version** brings its guide. Everything here belongs into the release commit, before the tag, in
this order. `cut` publishes `site/content` as it is, and after it a correction must be made twice, in `site/content` and
in `site/versions/vX.Y/content`:

1. Write `docs/releases/v1.1.0.md`. The website makes a page of it, and the home page links to it:
   `site/check-offline.sh` fails after the cut without it.
2. Read `docs/ROADMAP.md` (the states, and what was not tried) and `docs/spec.md` for what contradicts the tag, and
   `site/content` for what stops being true, above all `docs/not-yet.md` ("What was tested, and how"), `docs/roadmap.md`
   (the Talos versions and their date), `accessibility.md` and the rows of `_index.md`:

   ```
   grep -rnE '[Nn]ot yet|not been tried|\b1\.[0-9]|[Pp]lanned|20[0-9][0-9]' site/content
   ```

3. Cut, check, and add everything:

   ```
   site/shared/versions.py cut 1.1.0
   A11Y=require site/check-offline.sh
   git add site docs/releases/v1.1.0.md
   ```

`cut` copies `site/content`, the guide of the coming release, to `site/versions/v1.1`, with the goldens it shows, and
makes it the version at the root of the site; the guides of the older minors stay under `/vX.Y/`. Pushing the tag then
deploys it. The workflow refuses the tag when the cut is missing: then cut, push to `main` and start the workflow there
by hand, as a tag is never moved. Between the release commit and the tag it deploys nothing, also not by hand;
`versions.py labels` then says that there is no such tag yet.

**A patch release** needs no cut: the website reads its number and date from the tag, and its notes get their page from
`docs/releases/`. `site/README.md`, "Versions", says how to change the guide in a patch.

**When the tags are pushed to a new repository,** switch Actions off there before the first push, and on again only when all
tags are there. GitHub takes a workflow from the commit that was pushed, and the tags up to v0.6.0 hold an older workflow that
builds, signs and publishes at every `v*` tag. For the same reason a ruleset should keep `v*` tags to the maintainer: whoever
may push a tag also chooses the workflows that run for it.

## Versions

`versionName` and `versionCode` are set in `app-android/build.gradle.kts`. `versionName` follows semantic versioning
and equals the tag without the `v`. `versionCode` starts at 1 for 0.1.0 and grows; a code is never reused, because Android
refuses to install a lower one over a higher one. One tag has one code, the same on GitHub and for every store. Google Play takes a code
only once: one that was uploaded is used up, also on a test track and also when GitHub never saw it, so the next try has the next code and,
if the tag was pushed, a new version. A store may miss a version. So far the code grew by one with each release, while a version name
can skip a number: 0.3.0 has code 4, 0.5.0 has code 5, 0.5.1 has code 6 and
0.6.0 has code 7, 0.7.0 has code 8, 0.8.0 has code 9, 0.8.1 has code 10, 1.0.0 has code 11, 1.0.1 has code 12, 1.0.2 has code 13, and there was no 0.4.0.

## CI

`.github/workflows/ci.yml` runs `./gradlew build detektCheck` and the hooks of `.pre-commit-config.yaml` on Linux for
every push to `main`, every pull request and on
demand, and `verifyBundleIsRelease`, so that a bundle that does not build or is not the APK's code shows before the release day.
`build` alone makes no bundle. It never signs: the release APK and the bundle it builds are unsigned. It takes talos-kmp from Maven Central, at the version in
`gradle/libs.versions.toml`, as a release does, and never builds it from a checkout.

Only a run on `main` writes the caches. Pull requests and other branches read them and write nothing, so code that `main` has not taken in cannot reach a later run on
`main` through a cache. `verify-release.yml` and `vulnerabilities.yml` write no cache.

No job needs a secret, so a pull request from a fork or from a bot is built like any other.

`vulnerabilities.yml` looks up what the app ships and what the build uses, on pull requests and every Wednesday (`CONTRIBUTING.md`,
"Dependencies"). `codeql.yml` reads the workflows and the scripts for faults; GitHub offers it for public
repositories, and it skips a private copy.

The workflows run on Linux only. Their permissions are `contents: read`, but CodeQL's, which may write its results. Every action is
pinned to a commit with its release in a comment, the same pin in every workflow, checkouts do not persist credentials, and `setup-gradle` validates the wrapper jars. Gradle checks every dependency
against `gradle/verification-metadata.xml` (see `CONTRIBUTING.md`, "Dependencies"). On failure, test reports, lint reports and the
screenshot differences are uploaded as the artifact `reports-named`, or
`reports-main` for the job against the library's `main`.
