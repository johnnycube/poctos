---
title: What poctos does not do yet
linkTitle: Not yet
weight: 10
---

poctos {{< version >}} is the first release: a read-only browser. These are not in it:

- **No logs and no dmesg.** They need followed log streams in the Talos API client first.
- **No writes of any kind:** no reboot, upgrade, reset or apply config. No write call of the Talos API exists in the
  app. If writes come, they will come behind a time-limited write window that a fresh authentication opens, as
  planned for pock8s, and a reset will never be one tap.
- **No QR import** of a talosconfig. Import a file or paste the text.
- **No Kubernetes view.** That is [pock8s](https://pock8s.johanneskueber.com), poctos's sibling for the Kubernetes
  side of the same cluster.
- **No Omni or proxy endpoints.** Whether talosconfigs of Omni clusters work is an open question.
- **Android only.** There is no iOS, desktop or web app. The shared code is multiplatform, but the connection to the
  Talos API runs on the JVM for now.
- **No store listing.** The APK is attached to each [GitHub Release](https://github.com/johnnycube/poctos/releases);
  [Obtainium](../install/#obtainium) can follow them.

The plan is in the repository's
backlog.
