---
title: Install and verify
description: Install poctos on Android 11 or newer from GitHub Releases, check the APK's SHA-256 signing fingerprint, and what the phone needs to run it.
weight: 1
---

poctos is not in the Play Store or on F-Droid. Each release is one signed APK on the project's GitHub Releases page.

## Requirements

- Android 11 (API 30) or newer.
- A screen lock (PIN, pattern or password). The vault refuses to work without one.
- A Keystore in secure hardware. On a device whose Keystore is software only, and that includes the Android emulator, a
  release of poctos stops at the lock screen and [says so](../troubleshooting/#this-device-keeps-keys-in-software-only).
- Network access from the phone to the Talos API of your machines (apid, port 50000 unless your talosconfig names
  another), directly or through a VPN.

## Download and install

1. On the phone, open [github.com/johnnycube/poctos/releases](https://github.com/johnnycube/poctos/releases) in the
   browser and download `poctos-<version>.apk` from the latest release.
2. Check its signature, as described in [Verify the APK](#verify-the-apk). That needs a computer.
3. Open the downloaded file. Android asks whether the browser, or the files app, may install apps: allow it, and go back.
4. Tap **Install**.

A new version installs over the old one and keeps your clusters. If Android refuses an update, do not uninstall poctos to
get around it: uninstalling deletes your clusters, and an APK with another signature is not from this project.

## Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs apps from their release pages and keeps them up to date.
An earlier signed release of poctos, 0.6.0, was installed with it on a phone; an update through it is not on record yet. Add this
address as the source:

```
https://github.com/johnnycube/poctos
```

Each release has exactly one APK, so Obtainium needs no filter. Releases are never marked as prereleases.

## Verify the APK

Check the signature before you install. Every poctos release is signed with the same key. It is poctos's own key,
not the one of pock8s. The SHA-256 fingerprint of its certificate is:

```
2e5bd25faf2c3e41106e89e50caa96c3ecd9f5b34aa7bf056cf32d9b82d4e357
```

With colons, as some tools print it:

```
2E:5B:D2:5F:AF:2C:3E:41:10:6E:89:E5:0C:AA:96:C3:EC:D9:F5:B3:4A:A7:BF:05:6C:F3:2D:9B:82:D4:E3:57
```

Download the APK and its checksum file `poctos-<version>.apk.sha256` to a computer. `apksigner` is part of the Android SDK
build tools. Run:

```
apksigner verify --print-certs poctos-{{< version >}}.apk
```

The line with `certificate SHA-256 digest:` must show the fingerprint above. Older build tools start that line with
`Signer #1`, build tools 37 with the signature scheme, for example `V3.0 Signer:`. An APK signed with another key is
not from this project. Do not install it.

To check that the download is complete, compare it with the checksum file:

```
sha256sum -c poctos-{{< version >}}.apk.sha256
```

## After the install

Open poctos. It starts locked: unlock it with your fingerprint or with the PIN, pattern or password of the phone. Face
unlock works where the phone rates it as strong. Then [add a cluster](../add-cluster/).
