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

Release APKs are attached to the GitHub Releases of this repository with their SHA-256. The maintainer builds, signs and
publishes them by hand, on their own computer, from a tag signed with their SSH key. No workflow holds the signing key.
So what you trust is the maintainer's key and computer, and there are two ways to check them: the certificate, and a
build of your own. Every release is signed with the same key, which is not pock8s's; its certificate's SHA-256
fingerprint is

```
2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57
```

Check it with `apksigner verify --print-certs poctos-<version>.apk` before installing. An APK signed with
another key is not from this project.

To see that an APK was built from the published source, build the tag yourself and compare the two with
`tools/compare-apks.py`, which names every file that differs but for the signature. `docs/RELEASING.md`, "Reproduce a
release", has the steps and what is known to differ. The workflow `verify-release.yml` does the same on GitHub when the
maintainer starts it for a tag.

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
