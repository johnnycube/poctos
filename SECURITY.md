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

You will get an acknowledgement within seven days. Fixes are developed in a private fork of the advisory and
published together with the advisory once a fixed release is available. Reporters are credited unless they
prefer otherwise.

Problems in the Talos API client library belong to [talos-kmp](https://github.com/johnnycube/talos-kmp) and its own
security policy. If you are unsure where a problem lives, report it here.

## Supported versions

There is no release yet. Once there is, only the latest release receives security fixes; the app is at 0.x and has
no long-term support branches.

## Scope

In scope: everything in this repository, including the vault and app lock, the import of talosconfig files and
pasted text, the CA pinning and mutual TLS through talos-kmp, the handling of untrusted text from machines, and the
build's supply chain (Gradle wrapper, dependency verification, CI workflow).

Out of scope: vulnerabilities in Android, Talos Linux or third-party dependencies themselves. Report those upstream,
but do tell us if poctos uses a dependency in a way that makes it exploitable. Attacks that need root access to the
device or a debuggable build are out of scope too.
