---
title: Guide
description: "The guide to poctos, the Talos Linux app for Android: install it, create a read-only talosconfig, add a cluster, read its machines and logs."
weight: 1
sidebar:
  open: true
---

This guide covers poctos {{< version >}}. poctos is a browser for [Talos Linux](https://www.talos.dev) clusters on
Android. It talks to the Talos API (apid) of your machines and reads, but for two writes: a reboot or a shutdown of one
machine, each only inside a write window you open and after a confirmation that names it.

1. [Install and verify](install/): get the APK and check its signature.
2. [Add a cluster](add-cluster/): create a read-only talosconfig, import it, review it.
3. [Members](members/): the machines of a cluster.
4. [A machine](machine/): status, version, memory and load, services and etcd.
5. [Reboot, shut down](writes/): the write window, the confirmation and what follows.
6. [Read-only and admin registrations](registrations/): one cluster twice, a reader to browse and an admin to change.
7. [Refresh](refresh/): when the screens ask again.
8. [Lock and vault](app-lock/): when the app locks and what that does.
9. [Android 17 local network access](local-network/): clusters on your LAN.
10. [Phones and tablets](layouts/): the dock, the rail and two panes.
11. [Keyboard and mouse](keyboard/): the keys, and what a pointer shows.
12. [About and licences](app-licences/): the version, the links, and the licences of the fonts and libraries.
13. [Troubleshooting and FAQ](troubleshooting/).
14. [What poctos does not do yet](not-yet/).
15. [Roadmap](roadmap/): what comes next and what is not planned.

The security model is on its own page: [Security](/security/). For the Kubernetes side of the same cluster, see
poctos's sibling [pock8s](https://pock8s.johanneskueber.com).
