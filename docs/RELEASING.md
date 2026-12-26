# Releasing poctos

A release is a `v<version>` tag in this repository, signed by the maintainer. Pushing it starts
`.github/workflows/release.yml`, which checks the tag, tests and builds the APK and leaves it unsigned in a draft release. The
maintainer signs that very file on their own computer with `tools/sign-release.py`, which then makes the release public. So the
published APK is the one GitHub built plus a signature, and the signing key is not on GitHub
([decision 0005](decisions/0005-releases-signed-locally.md)). Obtainium follows the public releases. Nothing is published to a store
yet. Up to 1.0.2 the maintainer built and signed the releases on their own computer; only 0.1.0 was built and signed by a workflow, with
the same key in GitHub's secrets.

GitHub comes first. Google Play is next: for it the build makes a second file, a bundle, which the maintainer builds on their own computer
and signs with an upload key of its own ("The upload key", "Publish on Google Play"). Google builds the APKs from it and signs them with
a key that Google generates; the release key below is never uploaded to Google. F-Droid is to follow later, without a date, as it judged
the project too new. It then carries the same signature as the GitHub releases, through reproducible builds (`docs/ROADMAP.md`,
"Distribution and signing"). `docs/fdroid/` holds the draft of the app's file for fdroiddata, `fastlane/metadata/android/en-US` the
listing for the stores.

A fork signs with keys of its own and has to change the application id, the certificate in `ReleaseSigning`
(`RELEASE_CERTIFICATE` in `build-logic`), `tools/sign-release.py`, `verify-release.yml`, `SECURITY.md`, the website and this document,
the repository in `tools/sign-release.py`, the keys in `.github/allowed_signers`, and the name.

talos-kmp has its own versions. Releases after 1.0.0 take it from Maven Central, at the version in
`gradle/libs.versions.toml`, and Gradle checks its files against the sums in `gradle/verification-metadata.xml`. Releases up to
1.0.0 built it from `../talos-kmp`, at the tag named in `.github/talos-kmp-ref` of their commit (for 0.1.0: `v0.1.1`, for
0.1.1: `v0.2.0`, for 0.2.0 and 0.3.0: `v0.3.1`, for 0.5.0: `v0.4.0`, for 0.5.1: `v0.4.1`, for 0.6.0: `v0.4.2`, for 0.7.0
and 0.8.0: `v0.7.0`, for 0.8.1: `v0.8.0`, for 1.0.0: `v1.0.0`).

## The release key

It is poctos's own, not pock8s's.

| What | Where |
| --- | --- |
| Keystore | PKCS12 with an EC P-384 key, alias `poctos`, kept outside the repository by whoever releases |
| Password | the same password protects store and key; kept in a file of mode 0600 beside the keystore, or wherever `POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE` says |
| On GitHub | nothing ("No secret") |
| Certificate SHA-256 | `2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57` |

The build has no place of its own to look for a key. Each setting is a Gradle property (`-P` or
`~/.gradle/gradle.properties`) or an environment variable of the same name. `tools/sign-release.py`, which signs what is published, goes
by the same names, but reads environment variables only and takes the password from a file only:

| Setting | Meaning |
| --- | --- |
| `POCTOS_RELEASE_KEYSTORE` | The path of the keystore, outside the repository. Needed to sign |
| `POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE` | A file with the password; without this setting the keystore's path plus `.password` |
| `POCTOS_RELEASE_KEYSTORE_PASSWORD` | The password itself; wins over the file. Prefer the file: a value on the command line ends up in the shell history and the process list. For a Gradle build only: `tools/sign-release.py` refuses to run while it is set |
| `POCTOS_RELEASE_KEY_ALIAS` | The alias; `poctos` without this setting |

What Gradle signs is not published: a release is signed by `tools/sign-release.py` ("Sign and publish"). What a Gradle build does with the
settings (`ReleaseSigning` in `build-logic`, wired in `app-android/build.gradle.kts`):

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
`playBundle` still sign. Such a bundle is not uploaded.

`releaseApk` copies the signed APK to `app-android/build/outputs/release/poctos-<version>.apk` and writes
`poctos-<version>.apk.sha256` beside it, and the list of what the app is built from, `poctos-<version>.cdx.json` ("The SBOM"). It
runs `verifyReleaseManifest` first. This is a signed build of one's own: the published APK is the one that GitHub built.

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
one password for the store and the key. The maintainer makes it once, outside the repository. The first line makes a random password in a
file that only you can read, so it is neither typed nor in the shell history. The name in `-dname` is only a label; without it keytool
asks for one:

```
(umask 077; openssl rand -base64 33 > <keystore>.password)
keytool -genkeypair -storetype PKCS12 -keystore <keystore> -storepass:file <keystore>.password -alias poctos-upload \
  -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=poctos upload"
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
`poctos-<version>.aab.sha256` beside it. The folder of `releaseApk`, `outputs/release`, stays as it is.

It stops before the first task when the key is missing or cannot be read, is not RSA of 2048 bits or more, or is the release key; when
the command line names `releaseApk` too, or `playBundle` abbreviated or, on the machine with the key, only as a word
(`help --task playBundle`). It refuses `-Ptaloskmp.local`, as `releaseApk` does. The upload key is never handed to the Android Gradle
plugin, which would sign the APK with it as well. The task is not tracked by Gradle: the signed bundle does not enter the build cache, and neither key nor password is an input of it.
With the configuration cache turned on, Gradle discards the entry of a build with `playBundle`, so no later build signs from it. The
files it wrote until then stay under `.gradle/configuration-cache`, encrypted, and may hold the password: delete that folder afterwards.

**Backup, loss.** Keep a backup as for the release key, but losing this key harms no installation: the owner of the account asks Google in
the Play Console to reset it, and uploads go on with a new one. The same after a leak. Whoever has it also needs the Play account to upload
anything, so that account is what to guard.

## Settings on GitHub

These settings keep anybody else from making a tag or a release here. The checks in the workflow do not: GitHub takes the workflow
from the tagged commit ("Who may sign a tag"). They are made before the first tag that `release.yml` builds is pushed. What keeps anybody
else from an update that installs over the app is the key, and that is not there.

- **Ruleset for `main`:** no deletion, no force push.
- **Ruleset for the tags `v*`:** only the maintainer may create one, nobody may move or delete one.
- **No environment and no secret:** delete the environment `release` if there is one, with its secrets ("No secret").
- **Actions, Runners:** no self-hosted runner. Nothing on the maintainer's computer checks which runner built the APK ("What is
  attested").
- **Actions, General:** only actions pinned to a full commit; approval for every run of an outside contributor; the workflow
  token reads only; Actions may not create or approve pull requests.
- **Security:** private vulnerability reporting, secret scanning and push protection on; CodeQL's default setup off, as
  `codeql.yml` does its work.

### No secret

The workflows of this repository need no secret. A workflow's own token reads what it needs.
Neither the release key nor the upload key is there, no workflow uploads to Google Play, and there is no service account for it. Neither
`RELEASE_KEYSTORE_BASE64` nor `RELEASE_KEYSTORE_PASSWORD` may ever exist there: the workflow `release.yml` of the tags up to v0.6.0 reads
them, signs and publishes, and whoever can write to the repository could start it.

`ci.yml` and the job `check` of `release.yml` fail if they can read one of the two. They cannot see a secret of an environment.
Nor do they know a signing key under another name. `tools/sign-release.py` sees both, as it runs with the maintainer's login: it signs
nothing while the repository or any of its environments has a secret, whatever its name. If a workflow ever needs one, its name goes into
`ALLOWED_SECRETS` there. By hand:

```
gh secret list --repo johnnycube/poctos
gh api repos/johnnycube/poctos/environments --jq '.environments[].name'
```

### Who may sign a tag

`.github/allowed_signers` holds the public SSH keys whose signature on a tag is accepted. The check reads the file from `main`,
not from the tagged commit, so it accepts no tag by a key that was taken out of it. To change a key, change the file on
`main` first, and then the file on the maintainer's computer.

Whoever can push to `main` can also add a key to that file. So `tools/sign-release.py` asks for more: the tag must be signed by a key of a
second file too, which lies on the maintainer's computer and which no pull changes ("The keys your computer trusts").

The check holds for an honest tag only. GitHub runs the workflow as the tagged commit has it, and the workflow runs
`tools/check-release.py` of that commit. Whoever may push a tag `v*` can point it at a commit of their own whose check passes
always, or at an older commit of `main`, which has no such check. So it keeps the maintainer from building the wrong commit,
and stops nobody else. Three things do: the ruleset for the tags; `tools/sign-release.py`, which checks on the maintainer's computer that
the tag is signed by a key of both files and is the same tag on GitHub; and the release key, without which no APK installs over the app.

## Release steps

Before the first release from a computer, do three things once: the settings of the repository ("Settings on GitHub"), the file with the keys
that your computer trusts, and git's settings for signing with your SSH key (both in "The keys your computer trusts"). Without them git
does not sign the tag of step 4 with the right key, and step 6 stops at its first command.

1. **talos-kmp is on Maven Central first.** If the release needs a talos-kmp change, release talos-kmp (its `docs/RELEASING.md`) and wait
   until Maven Central serves it. Then put its version into `gradle/libs.versions.toml`, write the sums of its files into
   `gradle/verification-metadata.xml` (`CONTRIBUTING.md`, "Dependencies"), and run `tools/check-library-signatures.py` and
   `./gradlew build`. This is a commit of its own on `main`, with a green CI before the next step.

   Gradle takes the sums from what it downloaded and checks no signature. The tool does: it downloads each file of talos-kmp that has
   a sum there, and says no unless it has that sum and a good signature by talos-kmp's key
   `F9C3E2329C2034ED0D2C4FFA398C902D77F63509`, which talos-kmp's `SECURITY.md` names. The public key is `gradle/talos-kmp.asc`. A
   key that has expired still counts, so that old releases stay checkable: revoking a key withdraws it, not its expiry. If
   talos-kmp ever gets another key, change that file and the fingerprint in the tool, and only to what its `SECURITY.md` says.

2. **Prepare.** The checkout is on `main`, clean, and CI is green. On `main`:
   `versionName` and `versionCode` in `app-android/build.gradle.kts` are the new version (see "Versions"),
   `docs/releases/v<version>.md` holds the release notes (rename the draft `docs/releases/unreleased.md` if there is one),
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` their short form for the stores (500
   characters at most), `README.md` names the version under "Status" and says what the release contains, "Versions" below has the new
   code, the draft in `docs/fdroid/` has the version, the code and a placeholder for the tag's commit, and
   `gradle/libs.versions.toml` names the talos-kmp release the app was tested against. The listing for the stores lies beside the
   changelogs: `title.txt`, `short_description.txt`, `full_description.txt` and `images/featureGraphic.png`, a picture of 1024 x 500 pixels that Google Play asks for.
   The screenshots and their descriptions are made as `branding/README.md`, "Screenshots of a store listing", says.
   `tools/check-release.py` checks most of this, the listing and its picture too; the workflow refuses a tag that it refuses.

   A new minor or major version also needs its guide on the website, in the same commit: see "The website" below. A patch
   release needs nothing there, unless it changed what the guide says.

   All of this is one signed commit. Push it to `main` and wait until CI is green: the next steps are for that commit, and
   `tools/check-release.py` refuses one that is not on `main`.

3. **Run the minified check** on an emulator, on the commit to be tagged and without `-Ptaloskmp.local`: the walk counts for the
   library the release is built with (see "The minified check").

4. **Check the commit, then tag it,** signed, check the tag, and push it. `tools/check-release.py` reads the commit, not the
   working tree; what it checks stands at its top. It compares with the tags of this clone, so fetch them first. A bundle of this
   commit can be tried on Google Play before the tag: "Try a bundle before the tag" below. The tag then goes on that same commit; if `main`
   has moved on, check that commit out first.

   ```
   V=1.1.0
   git fetch --tags && tools/check-release.py "v$V" && tools/check-library-signatures.py &&
     git tag -s "v$V" -m "poctos $V" && tools/check-release.py --tagged "v$V" &&
     git push origin "v$V"
   ```

5. **Wait for the draft.** `gh run watch` without a number asks which run to watch, and other workflows run too, so name the one of the tag:

   ```
   gh run watch --exit-status "$(gh run list --workflow release.yml --branch v1.1.0 --limit 1 --json databaseId --jq '.[0].databaseId')"
   ```

   The jobs of `release.yml`:
   - `check` runs `tools/check-release.py --tagged`: the tag is signed by a key of `.github/allowed_signers`, names itself and a
     commit of `main`, and that commit has the notes, the version and a new `versionCode`. It also looks that there is no
     release yet, that no signing secret is on GitHub and that the repository is public, and runs `tools/check-library-signatures.py`:
     the files of talos-kmp are signed by its key. Nothing is built before.
   - `build` checks out that commit and runs `./gradlew build detektCheck`, so tests, screenshots and lint gate the release. Gradle
     refuses a file of talos-kmp, or of any other library, that does not have its sum in the commit's
     `gradle/verification-metadata.xml`. The APK it hands over is unsigned.
   - `attest` lets GitHub attest the unsigned APK and the SBOM ("What is attested").
   - `draft`, the only job with `contents: write`, checks that the files are the ones of `build` and that the tag still names the
     commit, and makes a draft release with the notes file. It holds `poctos-<version>-unsigned.apk`, the SBOM
     `poctos-<version>.cdx.json`, and `poctos-<version>-unsigned.sha256` with the checksums of both.

   No job uses a cache or reads a secret. Only those who may write to the repository see a draft. **Do not publish it on the website of
   GitHub:** it holds an APK that no phone installs, and the next step makes it public.

6. **Sign, try and publish** on your own computer, see below. The server that mirrors this repository also deploys the website at the tag, so
   from then until you publish, the website names a version that is not there yet. Expect an hour or more: the workflow runs the whole build,
   and then come the signature, your own build of the tag and the phone. To keep it short, have these ready before you push the tag: the
   second clone, built once so that Gradle has its downloads; the phone; the keys; and the settings named at the top of this section.

7. **Check the published release:** download the APK and run the commands of "Verify" below, and check it on a phone
   ("Check a release on a phone").

8. **Build it again and compare:** `gh workflow run verify-release.yml -f tag=v1.1.0` ("Reproduce a release").

9. **For Google Play:** "Publish on Google Play", with the same tag. A bundle that was tried before the tag goes to production as it is; it is
   not built again.

**1.1.0 is the first release that goes this way.** Neither `release.yml` nor `tools/sign-release.py` had made a release before it, and no
trial without a version is possible: both refuse a prerelease tag, and the workflow refuses a branch. What to do if it does not work
the first time stands in "If a step fails". The case that costs a version is a fault in the workflow itself: it comes from the tag, so it cannot
be repaired for that tag ("A new version in the place of a tag").

### Sign and publish

`tools/sign-release.py` needs `git`, `gh` 2.67.0 or newer with the login of somebody who may write to the repository, a JDK, the build
tools 37.0.0 under `ANDROID_HOME`, `POCTOS_RELEASE_KEYSTORE` with the password file ("The release key"), and the file of the next
section. An older `gh` could report success where there was no attestation (CVE-2025-25204), so the script refuses it. No Gradle runs.

1. **Sign without publishing,** in a clean checkout of `main`. Keep the `&&`: the script runs beside the key, so nothing of it may run before
   the commit it comes from is checked.

   ```
   git pull --ff-only --verify-signatures && git -c gpg.minTrustLevel=fully verify-commit HEAD &&
     git fetch --tags && tools/sign-release.py --no-publish v1.1.0
   ```

   `git pull` refuses a new commit that no key of yours signed, and `git verify-commit` looks at the one that is there when nothing is new. If
   one of them says no, read what the commits changed before you go on. Both look at the last commit only: signing a commit on top of
   those of others vouches for them.

2. **Build the tag yourself and compare,** in a second clone as under "Reproduce a release", with the APK that was just signed:

   ```
   tools/compare-apks.py "<the first checkout>/build/signing/v1.1.0/poctos-1.1.0.apk" .
   ```

   This is the only check before publication that does not rely on the runner that built the APK ("What is attested").

3. **Try the APK** on a real device: a public release is never replaced, so a fault found later needs a new version. The draft on GitHub has
   only the unsigned APK; the signed one and its checksum are in `build/signing/v1.1.0` of the first checkout. Run the commands of
   "Verify" there, then `adb install -r poctos-1.1.0.apk`, and go on with steps 2 to 9 of "Check a release on a phone".

4. **Publish:** `tools/sign-release.py v1.1.0`. It repeats every check and publishes the very APK that was tried, if
   `build/signing/v1.1.0` still has it.

What the script checks before it signs:

- The checkout has no changes and is a commit of `main`. That commit is signed by a key your computer trusts.
- The tag is signed by such a key that is in `.github/allowed_signers` of `main` as well, names a commit of `main` and is the same tag on
  GitHub.
- No secret is on GitHub, and there is one draft for the tag with only the files expected.
- The unsigned APK and the SBOM have the workflow's checksums, and GitHub's attestation says that `release.yml` made them
  from this tag and commit.
- The key in the keystore has the certificate above.

Then it signs with `apksigner`, v2 and v3, and checks the result: the release key alone signed it, the APK is the unsigned one but for the
signature (`tools/compare-apks.py`), and it is `io.github.johnnycube.poctos` with the tag's `versionName`. It uploads
`poctos-<version>.apk` and `poctos-<version>.apk.sha256`, downloads and compares them, and removes the unsigned APK and its
checksums. As the last step it makes the release public, with the APK, its checksum and the SBOM: not a prerelease, because Obtainium
skips those by default, and with one `.apk` only. With `--no-publish` it stops after the checks of the signed APK and changes nothing on
GitHub. It prints neither the key nor the password, and does not read the password itself.

For a release that is public already it changes nothing, but checks the APK's checksum, signature, package and version and the
attestation of the SBOM. It compares the APK with the unsigned one only if `build/signing/v1.1.0` still has that, and says so.

### The keys your computer trusts

The script and `.github/allowed_signers` both come from GitHub's `main`. Whoever took over the account could change the script, or add a
key of their own and sign a tag with it. So the computer that holds the release key has a file of its own, outside the repository, with
the public key that you sign commits and tags with. Set it up once, from your own key and not from the file in the repository:

```
mkdir -p ~/.config/git
echo "maintainer namespaces=\"git\" $(cat ~/.ssh/id_ed25519.pub)" > ~/.config/git/allowed_signers
git config --global gpg.ssh.allowedSignersFile ~/.config/git/allowed_signers
git config --global gpg.format ssh
git config --global user.signingkey ~/.ssh/id_ed25519.pub
```

The second line replaces the file. If you have one already, look at it first and add the line with `>>` where it is missing. The last two
let `git tag -s` and `git commit -S` sign with that SSH key; without them git takes OpenPGP.

`git pull --verify-signatures`, `git verify-commit` and the script use the file; without it all three refuse. The script also refuses a file
inside the repository. A commit made on GitHub's website, the merge button included, is signed by GitHub or by nobody, and is refused
too: the last commit of `main` must be yours.

### If a step fails

| What happened | What to do |
| --- | --- |
| A job of `release.yml` failed for a reason outside the code, such as the network | "Re-run failed jobs", within 7 days, or `gh workflow run release.yml --ref v1.1.0`. `--ref` must be the tag: a run from a branch is refused |
| `draft` says that there is a draft already, or a draft lacks a file | `gh release delete v1.1.0` without `--cleanup-tag`, which would delete the tag; then run the job again. Look first that it is a draft and no public release |
| `tools/sign-release.py` was interrupted, or GitHub did not answer | Run it again. It looks at what the draft holds, repeats every check and goes on from there |
| It says that a file does not fit: another checksum, no attestation, a file that does not belong there, a signed APK of unknown origin | Do not sign by hand. Find out where the file comes from. Then delete the draft and let the workflow build again |
| It lacks the unsigned APK, which an earlier run on another computer removed | Go on where `build/signing/v1.1.0` is, or delete the draft and let the workflow build again |
| It says that HEAD has no good signature | Read what the commits changed, the script first. If they are what you want, put a signed commit of your own on top of `main` |
| The draft was published by hand, so the release is public without the signed APK, and the script says that it does not hold exactly its files | `gh release edit v1.1.0 --draft=true`, then run the script: it goes on with the draft. No phone installs the unsigned APK, so nobody has it on one |
| It says that something else is wrong with a public release, such as another signature or checksum | `gh release edit v1.1.0 --draft=true` first, so that nobody else gets it. Then find out where the file comes from. If anybody may have fetched it, say so in a new version and do not use this one again |
| It has a fault itself | Mend it on `main`. The script of a later commit of `main` signs an older tag too |
| `release.yml` has a fault itself | The tag is used up, as the workflow comes from it. Mend it on `main` and release a new version, see below |
| The code has a fault | Delete the draft and release a new version, see below; a tag is never moved |
| GitHub cannot build | Wait. An APK of a local Gradle build is not published in its place |

#### A new version in the place of a tag

A tag that led to no release stays where it is, and the next patch version takes its place, for example 1.1.1 with code 15 for 1.1.0. Delete the
draft if there is one. In one signed commit on `main`, beside the repair:

- `git mv docs/releases/v1.1.0.md docs/releases/v1.1.1.md`, and change the version in it. 1.1.0 was never public, so its notes are those of
  1.1.1, and a sentence says that there is no 1.1.0.
- `git mv` the changelog for the stores to `15.txt`, and raise both numbers in `app-android/build.gradle.kts`.
- `site/shared/versions.py cut 1.1.1`, which changes the version the website shows and leaves the guide as it is. Without it the home page
  still links the notes of 1.1.0, and `site/check-offline.sh` fails.
- The other places that step 2 of "Release steps" names, and those that say in which version something came: `docs/ROADMAP.md` and
  `site/content/docs/roadmap.md` with its copy in `site/versions/v1.1`.

Then go on from step 2, with the push. The website goes on naming 1.1.0 until the new tag is pushed: its workflow deploys nothing older than the newest
tag, so there is no way back for the time between. A bundle of 1.1.0 that Google Play already has is not moved to production: it has another
version than anything on GitHub.

### Publish on Google Play

Google Play gets the same version from the same commit, by hand: nothing here uploads anything. The bundle is no part of the GitHub
release, and the one that is uploaded is not built there: `playBundle` builds and signs it on the maintainer's computer. What ties it to the
release is the comparison below: its code, native libraries and assets must be those of the published APK, which GitHub built.

A code is taken only once ("Versions"), so **one code has one bundle, and it is built once**: before the tag, if it is to be tried on Google
Play first, or else after "Sign and publish". Keep the uploaded `.aab` with its `.sha256` outside the clone, which the next build changes.

#### Build and check the bundle

Work in a clone of its own, clean, at the commit of the release: before the tag a fresh clone with that commit checked out; after it, the second
clone of step 2 of "Sign and publish". Set `POCTOS_PLAY_UPLOAD_KEYSTORE`. `mise exec --` runs a command with the JDK of `mise.toml`,
whatever `JAVA_HOME` says:

```
mise trust && mise install
mise exec -- ./gradlew --no-build-cache :app-android:playBundle
cd app-android/build/outputs/play
sha256sum -c poctos-1.1.0.aab.sha256
mise exec -- jarsigner -verify poctos-1.1.0.aab
mise exec -- keytool -printcert -jarfile poctos-1.1.0.aab    # the upload certificate
```

The file to upload is this one, in `outputs/play`. The Android Gradle plugin leaves another, `app-android-release.aab`, in
`outputs/bundle/release`: it is unsigned and not for upload.

`jarsigner` must say `jar verified`. It also warns that the certificate chain is invalid ("PKIX path building failed"), that the certificate is
self-signed and that there is no timestamp: nobody but you vouches for an upload key, and Google Play asks for no more. Then read the
bundle with bundletool, whose version is in `mise.toml` too, and compare it with an APK:

```
APK=../apk/release/app-android-release-unsigned.apk    # before the tag; after publication: the downloaded poctos-1.1.0.apk
bundletool() { mise exec -- java -jar "$(mise where github:google/bundletool)"/bundletool-all-*.jar "$@"; }
bundletool validate --bundle poctos-1.1.0.aab && echo VALID
bundletool dump config --bundle poctos-1.1.0.aab | grep -i alignment       # PAGE_ALIGNMENT_16K
bundletool dump manifest --bundle poctos-1.1.0.aab | grep -i version       # versionCode and versionName of the release
bundletool build-apks --mode=universal --bundle poctos-1.1.0.aab --output universal.apks
unzip -o universal.apks universal.apk
../../../../tools/compare-apks.py --content "$APK" universal.apk
rm universal.apks universal.apk
```

`validate` lists the files of the bundle and says nothing of success itself, so `VALID` must be printed at the end. Warnings of the JDK
about `sun.misc.Unsafe` come from bundletool and mean nothing here.

The last line of `compare-apks.py` must begin with `SAME CONTENT`. After publication that says that Google will build from the code that is
on GitHub. Before the tag there is no published APK, so the comparison is with the unsigned APK of the same build, and is made again with the
published one later. Otherwise the bundle is not uploaded. Never name a key to `build-apks`: without one it signs with the debug key of this
computer, or not at all, and its APKs are for this comparison only.

#### Try a bundle before the tag

This shows what only Google can show, while a fault costs no version yet.

1. The commit is on `main` with a green CI, and step 3 of "Release steps" is done. In the clone, `tools/check-release.py v1.1.0` and
   `tools/check-library-signatures.py` pass.
2. Build and check the bundle as above, copy it with its `.sha256` out of the clone, and upload it to the internal test.
3. Do what "Verify a Play build" and "Check a release on a phone" say, with the unsigned APK in the place of the published one. Keep Google's
   universal APK too.
4. **If all is well,** tag that same commit and go through steps 4 to 8 of "Release steps". Then compare the kept files with the published APK
   in the clone, with the function `bundletool` from above:

   ```
   KEPT=<the folder with the kept bundle>
   (cd "$KEPT" && sha256sum -c poctos-1.1.0.aab.sha256)
   bundletool build-apks --mode=universal --bundle "$KEPT/poctos-1.1.0.aab" --output "$KEPT/universal.apks"
   unzip -o "$KEPT/universal.apks" universal.apk -d "$KEPT"
   tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" "$KEPT/universal.apk"
   tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" "<the universal APK of Google>"
   ```

   Both comparisons must say `SAME CONTENT`. Then move the bundle that Google Play has to production. Do not build or upload another one: its code is
   used up.
5. **If something is wrong,** mend it on `main`. The version stays, as nothing was tagged, but the code is used up: raise `versionCode`, rename the
   changelog to it, and change it under "Versions" and in `docs/fdroid/`. Then start again at 1.

#### Upload

Upload the bundle in the Play Console, first to the internal test. Move the same bundle to production when "Verify a Play build" and
"Check a release on a phone" are done and the release on GitHub is public. In the Console:

- **Automatic protection is off,** at every release. It changes the code, and then no Play build can be compared.
- **App signing:** Google generates the key. Never choose to provide a key of your own; the release key stays here.

### Verify a Play build

Google builds the APKs from the bundle and signs them, so they are never the APK of GitHub byte for byte. The code, the native libraries and
the assets are the same files, and they can be compared; the manifest and the resources cannot, as they have another form. Compare
with `tools/compare-apks.py --content`, which fails on a file that is changed, extra or missing in those three, and says what it did not compare.

Before the tag there is no APK on GitHub: then take the unsigned one of your own build, as under "Build and check the bundle".

**The maintainer, after the upload:** download the signed universal APK that the Console offers for the bundle, then

```
tools/compare-apks.py --content "<the downloaded>/poctos-1.1.0.apk" <the universal APK of Google>
apksigner verify --print-certs <the universal APK of Google>
```

The certificate must be one that the Console shows as app signing key.

**On a phone** an installation from Google Play is several APKs: the base, one with the libraries of its processor, one with the pictures of its
screen, and one with texts of its language. Compare all of them together:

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

### What is attested

`release.yml` builds the APK, so GitHub can say, signed, which workflow built it from which commit. The job `attest` does that for the
unsigned APK and the SBOM, before the draft is made. It is the only job that may sign such a statement, and it runs nothing of this
repository. GitHub attests for a private repository only in its Enterprise plan, so the workflow stops in a private copy before it
builds. Releases up to 1.0.2 have no attestation. The bundle for Google Play has none either, as no workflow builds the
one that is uploaded.

What it says is limited to the workflow, the tag, the commit, and that the job `attest` ran on a runner of GitHub's. The files come from the
job `build`, and the statement says nothing of the runner of that one: somebody with admin rights on the repository who got `build` onto a
runner of their own would get their file attested too. Against that stand the setting "no self-hosted runner", and your own build
of the tag before publication ("Sign and publish").

`tools/sign-release.py` signs only an APK with this attestation. The published APK has another checksum, because of its signature, so
`gh attestation verify` does not know it. For the SBOM anybody can ask:

```
gh attestation verify poctos-1.1.0.cdx.json --repo johnnycube/poctos \
  --signer-workflow johnnycube/poctos/.github/workflows/release.yml --source-ref refs/tags/v1.1.0
```

`--source-ref` belongs to it: whoever can write to the repository could change the workflow on a branch and let it attest any file,
but only the maintainer can make the tag. For the APK the check that counts is the certificate of the signature ("Verify"), and that it
holds what the source gives is shown by building it again ("Reproduce a release").

### Verify

With `$ANDROID_HOME/build-tools/37.0.0/` on the path:

```
sha256sum -c poctos-1.1.0.apk.sha256
apksigner verify --verbose --print-certs poctos-1.1.0.apk
apksigner verify --verbose --min-sdk-version 24 poctos-1.1.0.apk
aapt2 dump badging poctos-1.1.0.apk | head -1
```

- `apksigner`: "Verifies", v1 false, v3 true, one signer, and the signer's "certificate SHA-256 digest" equal to the
  fingerprint above (apksigner prints it in lower case without colons:
  `2e5bd25faf2c3e41106e89e50caa96c3ecd9f5b34aa7bf056cf32d9b82d4e357`). The first command reports v2 as false because
  it only checks what Android 11 and newer read, and they read v3; the second one, for older platforms, shows that
  the v2 signature is there and valid.
- `aapt2`: `package: name='io.github.johnnycube.poctos' versionCode='14' versionName='1.1.0'`.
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
mise trust && mise install
mise exec -- ./gradlew --no-build-cache :app-android:assembleRelease
tools/compare-apks.py "<the downloaded>/poctos-$V.apk" .
```

`mise exec --` (<https://mise.jdx.dev>) runs Gradle with the JDK of `mise.toml`, whatever `JAVA_HOME` says; the file names a JDK from 0.8.1 on. Without mise, `JAVA_HOME` must be that
very JDK. Another one of the same version can compress differently, and then the comparison fails, see "What must be the same" below.

A release up to 1.0.0 also needs talos-kmp beside it, at the tag its `.github/talos-kmp-ref` names. Clone poctos first,
then talos-kmp, then build:

```
V=1.0.0
git clone --branch "v$V" https://github.com/johnnycube/poctos
git clone --branch "$(cat poctos/.github/talos-kmp-ref)" https://github.com/johnnycube/talos-kmp
cd poctos
mise trust && mise install
mise exec -- ./gradlew --no-build-cache :app-android:assembleRelease
tools/compare-apks.py "<the downloaded>/poctos-$V.apk" .
```

The last line must print `IDENTICAL apart from the signature`. `tools/compare-apks.py` (Python 3, nothing else) takes two APKs, or a checkout
with one release APK built in it, and otherwise names each file that differs: in content, compression, time, mode,
order or alignment. It leaves out the signing block, the zeros that align it and the offset it moves, and refuses a
signing block that holds anything but signatures. It does not check who signed: that is `apksigner verify` under
"Verify". Compare the unsigned APK as the build wrote it: `apksigner sign` aligns every file anew, unless
`--alignment-preserved true` is given, as `tools/sign-release.py` does. An APK from Google Play is
compared in another way, see "Verify a Play build".

**0.6.0** holds a file that a build from a clone does not match, `META-INF/version-control-info.textproto`. The Android
Gradle plugin wrote the commit into it, or one of two errors when it found no `.git` folder: 0.6.0 was built in a git
worktree. Later releases leave it out. The releases before 0.6.0 were not compared.

**What must be the same,** beside the source:

- **The build of the JDK that runs Gradle, not only its version.** The Android Gradle plugin compresses with the JDK's zlib: 58 files
  (the app's assets, Java resources) and the two baseline profiles, which hold compressed data. Temurin brings the classic one;
  Homebrew's JDK uses zlib-ng, which packs the same bytes differently, though every file unpacks to the same content. `JAVA_HOME` must be
  the Temurin of the table: `mise exec -- ./gradlew ...` sees to it. 0.6.0 is the exception: it was matched with Homebrew's 27.0.1.1.
- **No build cache.** It can hold files that another JDK compressed on the same computer. The APK of 1.0.2, as first published on
  25 December 2026, had such files, and a build of its tag did not give it; it was replaced the same day by one built without the cache.
  Hence `--no-build-cache` above and in the workflows.
- **The Android SDK packages** in the table: Gradle checks `aapt2` and R8, which come from Maven, but not the platform and the build
  tools.
- **An installed NDK.** With one, the plugin strips the native libraries; without one it packs them as they are. The
  libraries come stripped, so LLVM's strip changed none of them.

The folder, the user, the home, the time zone, the language, the umask, the number of processors and the time of the
build made no difference. This was tried on 16 December 2026 with the code after 0.6.0, on one Linux machine: two builds without the build
cache, the second with another folder, user, home, SDK path, time zone, language and umask, gave the same unsigned APK, bit for bit.

`.github/workflows/verify-release.yml` does the same on a runner, started by hand with the name of a tag: it builds the
unsigned APK with the JDK of the tag's `mise.toml` and without any cache, downloads the APK of the GitHub Release, checks
its checksum and that the release key alone signed it, and compares the two, and then the published SBOM with the one it
writes. For a release up to 1.0.0 it checks out talos-kmp beside poctos, as above. It may only read, signs nothing and publishes nothing, and
runs no test. It does not see a draft, so it runs after the release is public; before that, compare by hand ("Sign and publish").

Its run for v1.0.0 on 21 December 2026 (run 50798185172) was `IDENTICAL apart from the signature`. The one for v0.8.1, the same day (run
50771942371), found every one of the 509 files with the same content, but 36 compressed differently and one with another header before it;
why is not known. A release that was not built with Temurin, such as 0.6.0, will differ too.

**F-Droid** relies on the same: its build server builds the unsigned APK from the tag, and publishes ours only if the signature of the APK on
GitHub fits the one it built. That holds because the published APK is GitHub's unsigned one plus a signature, nothing moved
(`tools/sign-release.py` compares the two before it publishes), and carries the name that the draft in `docs/fdroid/` gives.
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
app's name, and nothing else; `app-android/src/release` may hold nothing at all, since what is there would reach the release
APK alone. It is part
of `./gradlew build`, and no minified APK is assembled without it. It has the demo cluster, as every build, but the demo proves
nothing about TLS and apid, so this check needs a throwaway cluster (`CONTRIBUTING.md`, "Live tests": the docker cluster and
its `os:reader` talosconfig). `$D` below is the directory that the commands there make; the talosconfig is `reader` in it.

```
./gradlew :app-android:verifyMinifiedIsRelease
adb install -r app-android/build/outputs/apk/minified/app-android-minified.apk
adb push "$D/reader" /sdcard/Download/reader-talosconfig.yaml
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

What earlier walks showed: a copy made in another app is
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
   V=1.1.0
   CERT=2e5bd25faf2c3e41106e89e50caa96c3ecd9f5b34aa7bf056cf32d9b82d4e357
   gh release download "v$V" --repo johnnycube/poctos --dir poctos-release && cd poctos-release &&
     sha256sum -c "poctos-$V.apk.sha256" &&
     test "$(apksigner verify --print-certs "poctos-$V.apk" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)" = "$CERT" &&
     adb install -r "poctos-$V.apk" && echo INSTALLED
   ```

   Before publication there is nothing to download: take the APK of `tools/sign-release.py --no-publish`, as step 3 of "Sign and publish" says.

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
before it on Google Play, if there is one.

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
builds, signs and publishes at every `v*` tag. The tags after 1.0.2 hold `release.yml`, which makes a draft for
each. For the same reason a ruleset keeps `v*` tags to the maintainer: whoever
may push a tag also chooses the workflows that run for it ("Settings on GitHub").

## Versions

`versionName` and `versionCode` are set in `app-android/build.gradle.kts`. `versionName` follows semantic versioning
and equals the tag without the `v`. `versionCode` starts at 1 for 0.1.0 and grows; a code is never reused, because Android
refuses to install a lower one over a higher one. One tag has one code, the same on GitHub and for every store. Google Play takes a code
only once: one that was uploaded is used up, also on a test track and also when GitHub never saw it, so the next try has the next code and,
if the tag was pushed, a new version. A store may miss a version. So far the code grew by one with each release, while a version name
can skip a number: 0.3.0 has code 4, 0.5.0 has code 5, 0.5.1 has code 6 and
0.6.0 has code 7, 0.7.0 has code 8, 0.8.0 has code 9, 0.8.1 has code 10, 1.0.0 has code 11, 1.0.1 has code 12, 1.0.2 has code 13, 1.1.0 has code 14, and there was no 0.4.0.

## CI

`.github/workflows/ci.yml` runs `./gradlew build detektCheck` and the hooks of `.pre-commit-config.yaml` on Linux for
every push to `main`, every pull request and on
demand, and `verifyBundleIsRelease`, so that a bundle that does not build or is not the APK's code shows before the release day.
`build` alone makes no bundle. It never signs: the release APK and the bundle it builds are unsigned. It takes talos-kmp from Maven Central, at the version in
`gradle/libs.versions.toml`, as a release does, and never builds it from a checkout: `settings.gradle.kts` refuses
`taloskmp.local` there.

Only a run on `main` writes the caches. Pull requests and other branches read them and write nothing, so code that `main` has not taken in cannot reach a later run on
`main` through a cache. `release.yml`, `verify-release.yml` and `vulnerabilities.yml` write no cache.

No job needs a secret, so a pull request from a fork or from a bot is built like any other.

`vulnerabilities.yml` looks up what the app ships and what the build uses, on pull requests and every Wednesday (`CONTRIBUTING.md`,
"Dependencies"). `codeql.yml` reads the workflows and the scripts for faults; GitHub offers it for public
repositories, and it skips a private copy.

All workflows run on Linux only. Their permissions are `contents: read`; the release's draft job alone gets
`contents: write`, its attest job the two of an attestation, and CodeQL the one to write its results. Every action is
pinned to a commit with its release in a comment, the same pin in every workflow, checkouts do not persist credentials, and `setup-gradle` validates the wrapper jars. Gradle checks every dependency
against `gradle/verification-metadata.xml` (see `CONTRIBUTING.md`, "Dependencies"). On failure, test reports, lint reports and the
screenshot differences are uploaded as the artifact `reports`.
