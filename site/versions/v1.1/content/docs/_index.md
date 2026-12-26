---
title: Guide
description: "The guide to poctos, the Talos Linux app for Android: install it, create a read-only talosconfig, add a cluster, read its machines and logs."
weight: 1
sidebar:
  open: true
---

This guide covers poctos {{< version >}}. poctos shows the machines of your [Talos Linux](https://www.talos.dev) clusters
on an Android phone or tablet. It talks to the Talos API of the machines, as `talosctl` does. It reads, and it can do two
things to a machine: reboot it and shut it down.

## From nothing to your first cluster

No cluster at hand? [Try the demo cluster](demo/): it needs no certificate and no network.

You need a running Talos cluster, `talosctl` with your admin talosconfig on a computer, and a phone that reaches the
machines, for example in the same Wi-Fi.

1. [Install poctos](install/) on the phone and unlock it.
2. On the computer, create a talosconfig that can only read:

   ```
   talosctl config new poctos-talosconfig --roles os:reader
   ```

   If `talosctl` asks for a node, add `-n` and the address of a control plane node.

3. Copy the file `poctos-talosconfig` to the phone, for example with a USB cable.
4. In poctos, tap **Add cluster**, then **Open file**, and choose the file.
5. Tap **Review**, look at what poctos shows, and tap **Import 1 cluster**.
6. On Android 17, tap **Grant access** when poctos asks for the local network.

Your machines are on the screen. Now delete the file from the phone and the computer; poctos does not need it any more.
Each step, and what to do when one fails, is in [Add a cluster](add-cluster/) and
[Troubleshooting](troubleshooting/).

## Using poctos

- [Members](members/): the machines of a cluster, and the cluster's health.
- [A machine](machine/): status, version, memory, services, disks, mounts, network and etcd.
- [Logs](logs/): follow the log of a service or of the kernel.
- [Reboot, shut down](writes/): the write window, the confirmation and what follows.
- [Read-only and admin registrations](registrations/): the same cluster twice, one key to look and one to change.
- [Refresh](refresh/): when the screens ask again.
- [Phones and tablets](layouts/), and [Keyboard and mouse](keyboard/).

## Safety and the app itself

- [Lock and vault](app-lock/): where your keys are, when the app locks, and the clipboard.
- [Android 17 local network access](local-network/): why Android asks.
- [Settings](settings/): the size of rows and keys.
- [About and licences](app-licences/): the version, the links and the licences in the app.
- [Security](/security/): the whole security model.

## Help and limits

- [Troubleshooting and FAQ](troubleshooting/).
- [What poctos does not do yet](not-yet/), and what was not tested.
- [Roadmap](roadmap/): what may come next and what is not planned.

For the Kubernetes side of the same cluster, see poctos's sibling [pock8s](https://pock8s.johanneskueber.com).
