---
title: Roadmap
description: What comes next in poctos up to 1.0, version by version, what is not planned, and which Talos Linux versions its client library covers.
weight: 14
---

poctos {{< version >}} reads Talos machines and can reboot or shut one down inside a write window. This page says what comes next, in which order, and what is not
planned. The versions are an order, not dates, and nothing on this page is in the app until the
[release notes](/releases/) say so. What is missing today is on [What poctos does not do yet](../not-yet/).

## What comes next

| Version | What it adds |
| --- | --- |
| 0.2 | **Proven on a phone.** Obtainium confirmed, and the release build confirmed on real phones. The smaller download and full machine names on phones came early, in 0.1.1 |
| 0.3 | **Logs.** Logs and dmesg of a machine and of a service: follow, pause and filter. 0.2.0 already has them |
| 0.4 | **More to read.** Disks, network links, addresses and mounts as `talosctl get` shows them. Cluster health. Warnings when a certificate is about to expire and when machines run different versions. 0.2.0 already has all of this |
| 0.5 | **Bridges.** Open the same cluster in [pock8s](https://pock8s.johanneskueber.com). Import a talosconfig from a QR code. Omni and proxy endpoints: imported, or refused with a reason. 0.5.0 has them; there was no 0.4.0 |
| 0.6 | **Writes behind a window.** Reboot and shutdown of a machine, and nothing else. Only inside a time-limited write window that you open with your fingerprint or device credential, and only with a certificate whose Talos role allows that call (`os:operator` or `os:admin`). With an `os:reader` certificate poctos stays a read-only browser. 0.2.0 already has both |
| 1.0 | **Release.** A full accessibility and tablet pass, a performance budget, a reproducible build, and a guide that covers every feature |

1.0 is released only after independent security, usability and architecture reviews.

Which Talos versions poctos can talk to follows its client library, talos-kmp. The library aims at the three newest
Talos minors, 1.12, 1.13 and 1.14 as of 15 December 2026, and counts a minor as tested only where a live run against
a cluster of that minor is recorded. Older minors may work; nothing is promised for them. Talos 1.15 has prereleases
only and is not supported yet; the library and poctos were tried early against one of them, v1.15.0-rc.0.

## Not planned

These come after 1.0 or never:

- **Upgrading a machine.** It comes after 1.0 at the earliest, once there is more experience with what can go wrong:
  the installer image of an Image Factory schematic, a skipped minor release, a downgrade. Use `talosctl upgrade`.
- **Force, a staged upgrade and the power-cycle reboot.**
- **A reboot or shutdown that takes etcd below its quorum, or of the only control plane node.** poctos refuses it;
  allowing it after a warning comes after 1.0 at the earliest.
- **Reset of a machine.** If it ever comes, only with the typed hostname and a second confirmation, never one tap.
- **Applying or patching a machine config.**
- **Bootstrap and etcd operations:** snapshot, defragmentation, removing a member.
- **An encrypted export and import of your clusters.** It comes after 1.0.
- **A client key held by the Android Keystore.** Today the key is sealed in the vault; see
  [Lock and vault](../app-lock/).
- **Signing in through Omni.** A context of an Omni talosconfig signs in with keys from a browser login to Omni and
  trusts Omni's web certificate; poctos would need both, a second way to trust a server. Such a context is refused
  with its reason; a talosconfig with a client certificate works. See [Omni](../add-cluster/#omni).
- **iOS and desktop apps.**
- **Google Play.** See "Where to get it".

## Where to get it

Today each release is one signed APK on GitHub Releases, which [Obtainium](../install/#obtainium) can follow.
The repository becomes public with 1.0, and F-Droid follows after that. Both carry the same signature, the project's own.

Google Play is not part of 1.0; it can follow later. A Google Play version would be signed with a different key: the
project's release key is not handed to Google. Android does not let an app signed with one key update an app signed
with another, so an install from Play and an install from GitHub or F-Droid could not update each other. Moving from
one to the other would mean uninstalling poctos, which deletes its vault and your clusters; you would then import
your talosconfigs again. An encrypted export and import of the clusters comes after 1.0.

