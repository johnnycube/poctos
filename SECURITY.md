# Security policy

poctos holds Talos client certificates and their private keys on a phone, and decides which CA to trust for a
cluster. A Talos client key with an admin role can reset or wipe machines, so security reports are welcome and
taken seriously.

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub's private vulnerability reporting:
open the repository's **Security** tab and choose **Report a vulnerability**
(<https://github.com/johnnycube/poctos/security/advisories/new>).

Do not open a public issue, pull request or discussion for a vulnerability.

A useful report contains:

- the app version or commit, the Android version and the device,
- what an attacker controls (for example a talosconfig, an apid response, another app on the device, or physical
  access to an unlocked or locked device),
- the impact, and steps or a test that reproduce it.

I answer as soon as I can. Fixes are developed in a private fork of the advisory and
published together with the advisory once a fixed release is available. Reporters are credited unless they
prefer otherwise.

Problems in the Talos API client library belong to [talos-kmp](https://github.com/johnnycube/talos-kmp) and its own
security policy. If you are unsure where a problem lives, report it here.

## Supported versions

Only the latest release receives security fixes. There are no long-term support branches.

## Verifying a release

Release APKs are attached to the GitHub Releases of this repository with their SHA-256 and the list of what they are built
from (SBOM). The release workflow (`.github/workflows/release.yml`) builds each one from a tag signed with the maintainer's SSH
key. The maintainer signs the APK that it built on their own computer and publishes it: the published APK is the built one plus a
signature. The key that signs the APK is not on GitHub, so whoever took over the account or a workflow there could not sign an update
that installs over the app. They could still try to have the maintainer sign it. Against that the maintainer's computer keeps its own list
of the keys it trusts, outside the repository, and signs only for a tag, and with a script from a commit, that one of them signed. This
rests on the maintainer checking that commit before running the script, and on building the tag themselves to compare, as GitHub's
statement below does not say which runner built the APK ([docs/RELEASING.md](docs/RELEASING.md), "Sign and publish").

The maintainer's script (`scripts/release.sh`) fetches the signing keys from a secret store of the maintainer's when it needs them, one at
a time, and keeps each in the clear only in a folder in memory, for the user alone, until the step that signs is over. The script leaves
no key on the disk. What stays there is the login to the store: a token in a file of the home folder. Until it expires or is revoked, a
program that runs as the maintainer, or a copy of the disk, is enough to fetch the keys and the service account as the script does. So the
token should be short-lived, be allowed to read these entries alone, and be revoked after a release. Keystores that the maintainer keeps
for the case that the store cannot be reached belong on a medium that is not connected; one that stays on the computer undoes all of this. A
computer that is taken over during a release still means a signing key that is taken.

The bundle for Google Play is GitHub's build too, signed with another key, the upload key. If the maintainer has set up a service account
of Google's, the script uploads with it. That account is in the same secret store and never on GitHub, and it is on the maintainer's
computer only during the upload, in memory. With it somebody could change the texts and pictures of the listing and the releases on
every track, production included. They could not bring a changed app to anybody without the upload key as well, and in no case an
update for the installs from GitHub, which need the release key. The upload runs fastlane and its libraries,
pinned by checksum, after both signing keys are gone ([docs/RELEASING.md](docs/RELEASING.md), "The keys come from OpenBao" and "Upload
with a service account").

This is so after 1.0.2. Older releases have no attestation, and those up to 0.8.0 no SBOM. The maintainer built and signed them on their
own computer, all but 0.1.0: a workflow built and signed that one with the same key, which was kept in GitHub's secrets then.

There are two ways to check the APK from GitHub. The first is the certificate. Every release there is signed with the same key, the release
key, which is not pock8s's; its certificate's SHA-256 fingerprint is

```
2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57
```

Check it with `apksigner verify --print-certs poctos-<version>.apk` before installing. An APK from GitHub, or from anywhere else but Google
Play, that is signed with another key is not from this project.

This is the check that counts. The second adds to it, a build of your own: [docs/RELEASING.md](docs/RELEASING.md), "Reproduce a
release", says how to build the APK from its tag and compare the two, byte for byte but the signature,
and what is known to differ. The workflow `verify-release.yml` does the same on GitHub when the maintainer starts it for a tag.

GitHub also states, signed, that the workflow made the unsigned APK, the unsigned bundle and the SBOM in this repository from the tag of
that version. The maintainer's tool signs no APK without that statement. The published APK has another checksum, because of its signature,
so you can ask for the statement for the SBOM only:

```
gh attestation verify poctos-<version>.cdx.json --repo johnnycube/poctos \
  --signer-workflow johnnycube/poctos/.github/workflows/release.yml --source-ref refs/tags/v<version>
```

Without `--source-ref` it would also accept a file that the workflow made on some branch.

**An install from Google Play,** where poctos is from 1.1.0 on, is signed by Google with app signing keys that Google generated for poctos and
keeps, not with the release key. So it shows another certificate, and it cannot update an install from GitHub or be updated by one. Google
signs with three keys. Android 16 and older see the first certificate alone. Android 17 and newer see the other two, of which the last is for a
post-quantum key, "PQC" in the Play Console:

```
65:FE:4F:13:4C:40:25:B9:56:C8:0B:16:76:4C:EB:84:38:2D:4A:E3:48:C2:F4:17:BD:50:09:50:EF:6B:07:5D
CC:0D:92:7E:E4:86:4D:AB:14:17:96:D7:A0:63:3E:7C:80:00:CD:5B:F3:18:BE:AC:61:28:E5:B2:BA:AC:D4:9E
D1:55:00:59:0B:4D:A7:E3:3E:9B:98:09:E5:50:17:D8:EB:4C:8A:84:BB:8D:99:57:16:7B:4E:50:AB:04:6B:AB
```

Which of them you see depends on the version of Android and on the tool: `apksigner` can show all three. An install that is said to be
from Google Play and shows none of them is not from this project. Google builds its APKs from the bundle of the same workflow run. The upload
key signs that bundle on its way to Google and nothing else: no installed app carries it. [docs/RELEASING.md](docs/RELEASING.md), "Verify a
Play build", says how to read the certificate of an install, and how to compare its code with the APK on GitHub.
That does not work for 1.1.1: Google added code of its own to that build, its automatic protection. Google's build of
1.1.2 has none: its code, native libraries and assets are those of the APK on GitHub.

## Scope

In scope: everything in this repository, including the vault and app lock, the import of talosconfig files and
pasted text, the CA pinning and mutual TLS through talos-kmp, the handling of untrusted text from machines, the
release signing and the build's supply chain (Gradle wrapper, dependency verification, the workflows).

Out of scope: vulnerabilities in Android, Talos Linux or third-party dependencies themselves. Report those upstream,
but do tell us if poctos uses a dependency in a way that makes it exploitable. Attacks that need root access to the
device or a debuggable build are out of scope too.

## Warranty

poctos is provided as is, without warranty. It is developed with the best intentions and with security in mind, but
no guarantees are given.
