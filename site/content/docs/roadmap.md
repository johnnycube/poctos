---
title: Roadmap
description: What poctos 1.1 does, what may come after it, what is not planned, and which Talos Linux versions its client library covers.
weight: 18
---

This page has no dates. Nothing under "What may come next" is in the app until the [release notes](/releases/) say so.
What is missing today is on [What poctos does not do yet](../not-yet/).

## What 1.1 does

- It imports a talosconfig from a file, the clipboard or a QR code, and keeps its key in an encrypted vault.
- It shows the machines of a cluster, the cluster's health, and warnings for certificates that run out.
- It shows one machine: status, version, memory, services, disks, mounts, network, etcd and logs.
- It reboots or shuts down one machine, inside a write window and after a confirmation.
- It opens the same cluster in [pock8s](https://pock8s.johanneskueber.com).
- It has a [demo cluster](../demo/) of made-up machines, to look at it without a Talos cluster.
- It makes the lines of a log higher and easier to tap, if you choose so in its [settings](../settings/).

## What may come next

- **An encrypted export and import of your clusters,** to move them to another phone.
- **Upgrading Talos on a machine.** An upgrade can go wrong in more ways than a reboot: the installer image, a skipped
  minor version, a downgrade. It waits until there is more experience. Until then, use `talosctl upgrade`.
- **Google Play** next, and **F-Droid** later. See [Where to get it](#where-to-get-it).
- **An iOS app.** There is no date for it, and no promise of one.

## Not planned

None of these is being worked on. Some may come one day, others never:

- **Force, a staged upgrade and the power-cycle reboot.**
- **A reboot or shutdown that etcd would not survive.** poctos refuses it; allowing it after a warning is not planned now.
- **Reset of a machine.** If it ever comes, only with the typed hostname and a second confirmation, never one tap.
- **Applying or patching a machine config.**
- **Bootstrap and etcd operations:** snapshot, defragmentation, removing a member.
- **A client key held by the Android Keystore.** Today the key is sealed in the vault; see
  [Lock and vault](../app-lock/).
- **Signing in through Omni:** after 1.0 or never. It would need a second way to trust a server. See [Omni](../add-cluster/#omni).
- **A desktop app.**

## Talos versions

Which Talos versions poctos can talk to follows its client library, talos-kmp. poctos 1.1.0 has talos-kmp 1.0.0, which is
tested with Talos 1.12, 1.13 and 1.14. Older minors may work; nothing is promised for them. Talos 1.15.0 came out on
23 December 2026. The library and poctos were tried with a prerelease of it, v1.15.0-rc.0, but 1.15 is not supported yet.

## Where to get it

Each release is one signed APK on GitHub Releases. F-Droid is to follow later; it judged the project too new, so there is no date. Both
will carry the same signature, the project's own.

Google Play is next. The version there will be signed with another key, because the project's release key is
not handed to Google. Android does not update an app with one that has another signature. So you could not move between
Google Play and the other two without uninstalling poctos, and that deletes your clusters from the phone.
