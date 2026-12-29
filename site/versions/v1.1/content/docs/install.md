---
title: Install and verify
description: Install poctos on Android 11 or newer from GitHub Releases or Google Play, check who signed it by the SHA-256 fingerprint, and what the phone needs.
weight: 1
---

Each release is one signed APK on the project's GitHub Releases page. From 1.1.0 on poctos is on Google Play too. It is not on F-Droid.

The two are signed with different keys: the APK on GitHub with the project's release key, the app on Google Play by Google. So one
cannot update the other. To change from one to the other, uninstall poctos first. That deletes your clusters, and there is no export yet:
you import your talosconfigs again.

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
get around it: uninstalling deletes your clusters. Either the poctos on your phone came from Google Play, or the APK is not from this
project: check it as below.

## Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs apps from their release pages and keeps them up to date.
An earlier signed release of poctos, 0.6.0, was installed with it on a phone; an update through it is not on record yet. Add this
address as the source:

```
https://github.com/johnnycube/poctos
```

Each release has exactly one APK, so Obtainium needs no filter. Releases are never marked as prereleases.

## Verify the APK

This is for the APK from GitHub. An app from Google Play has other certificates, see
[below](#verify-an-install-from-google-play).

Check the signature before you install. Every poctos release on GitHub is signed with the same key. It is poctos's own key,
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
`Signer #1`, build tools 37 with the signature scheme, for example `V3.0 Signer:`. An APK you downloaded that is signed with another key is
not from this project. Do not install it.

To check that the download is complete, compare it with the checksum file:

```
sha256sum -c poctos-{{< version >}}.apk.sha256
```

## Verify an install from Google Play

Google builds the APKs for your phone from the project's bundle and signs them with app signing keys that Google generated for poctos. The
project's release key is never given to Google. There are three of these keys. The SHA-256 fingerprints of their
certificates, as `apksigner` prints them:

```
65fe4f134c4025b956c80b16764ceb84382d4ae348c2f417bd500950ef6b075d
cc0d927ee4864dab141796d7a0633e7c8000cd5bf318beac6128e5b2baacd49e
d15500590b4da7e33e9b9809e55017d8eb4c8a84bb8d9957167b4e50ab046bab
```

With colons, as some tools print them:

```
65:FE:4F:13:4C:40:25:B9:56:C8:0B:16:76:4C:EB:84:38:2D:4A:E3:48:C2:F4:17:BD:50:09:50:EF:6B:07:5D
CC:0D:92:7E:E4:86:4D:AB:14:17:96:D7:A0:63:3E:7C:80:00:CD:5B:F3:18:BE:AC:61:28:E5:B2:BA:AC:D4:9E
D1:55:00:59:0B:4D:A7:E3:3E:9B:98:09:E5:50:17:D8:EB:4C:8A:84:BB:8D:99:57:16:7B:4E:50:AB:04:6B:AB
```

Android 16 and older see the first certificate alone. Android 17 and newer see the other two: a classical one, and one of a post-quantum
key, made to hold against quantum computers too, which Google calls "PQC". `apksigner` may show all three, whatever your phone runs.

Google Play gives you no file to check before, so check the app after the install, on a computer with `adb` and `apksigner`, and with USB
debugging allowed on the phone:

```
adb shell pm path io.github.johnnycube.poctos | sed 's/^package://' | tr -d '\r' |
  while read -r apk; do adb pull "$apk" . < /dev/null; done
apksigner verify --print-certs base.apk
```

Each signer's `certificate SHA-256 digest:` must be one of these three. A line that begins with `Source Stamp Signer` does not count: it is
Google's mark of where the file came from.

If it shows the fingerprint under [Verify the APK](#verify-the-apk) instead, your install is the one from GitHub. If it shows any other, the
app is not from this project: uninstall it.

The project signs what it uploads to Google with a key of its own for that, the upload key. No installed app carries that one.

## After the install

Open poctos. It starts locked: unlock it with your fingerprint or with the PIN, pattern or password of the phone. Face
unlock works where the phone rates it as strong. Then [add a cluster](../add-cluster/).
