---
title: What poctos does not do yet
linkTitle: Not yet
weight: 10
---

poctos {{< version >}} is a read-only browser. The step-by-step check of a release build on a real phone is still
open. The release code of 0.1.1 was checked on the Android emulator; 0.1.0 has run on a real phone against a real
Talos cluster. So that the vault key sits in secure hardware on a phone is known only indirectly: a release build
refuses a key in software. 0.2 runs that check.

These are not in it:

- **No logs and no dmesg.** They need followed log streams in the Talos API client first. Planned for 0.3.
- **No writes of any kind:** no reboot, shutdown, upgrade, reset or apply config. No write call of the Talos API
  exists in the app. Reboot, shutdown and upgrade are planned for 0.6, behind a time-limited write window that a
  fresh authentication opens, as planned for pock8s. Reset and changes to the machine config are not planned.
- **No QR import** of a talosconfig. Import a file or paste the text. Planned for 0.5.
- **No Kubernetes view.** That is [pock8s](https://pock8s.johanneskueber.com), poctos's sibling for the Kubernetes
  side of the same cluster.
- **No Omni or proxy endpoints.** Whether talosconfigs of Omni clusters work is an open question; 0.5 answers it.
- **Android only.** There is no iOS, desktop or web app. The shared code is multiplatform, but the connection to the
  Talos API runs on the JVM for now.
- **No store listing.** The APK is attached to each [GitHub Release](https://github.com/johnnycube/poctos/releases);
  [Obtainium](../install/#obtainium) can follow them. F-Droid is planned for 1.0; Google Play is not part of 1.0.

What comes in which version, and what is not planned, is on the [Roadmap](../roadmap/) page.
