---
title: What poctos does not do yet
description: "What poctos cannot do yet: no upgrade, reset or config change of a Talos machine, no QR import, no Omni endpoints, no Kubernetes view."
linkTitle: Not yet
weight: 13
---

poctos {{< version >}} is a read-only browser but for two writes behind a write window. The step-by-step check of
a release build on a real phone is still open. The release code of 0.1.1 and of 0.2.0 was checked on the Android
emulator; 0.1.0 has run on a real phone against a real Talos cluster. So that the vault key sits in secure
hardware on a phone is known only indirectly: a release build refuses a key in software. That check is still to
come.

These are not in it:

- **No writes but two:** reboot and shutdown of one machine, behind a write window (see
  [Writes](../writes/)). No upgrade, no reset, no apply config, no force, no power cycle, and no writes to several
  machines at once. Reset and changes to the machine config are not planned.
- **No export of the action log.** The machine shows its last write; the log itself stays in the app.
- **No QR import** of a talosconfig. Import a file or paste the text. Planned for 0.5.
- **No Kubernetes view.** That is [pock8s](https://pock8s.johanneskueber.com), poctos's sibling for the Kubernetes
  side of the same cluster.
- **No Omni or proxy endpoints.** Whether talosconfigs of Omni clusters work is an open question; 0.5 answers it.
- **Android only.** There is no iOS, desktop or web app. The shared code is multiplatform, but the connection to the
  Talos API runs on the JVM for now.
- **No store listing.** The APK is attached to each [GitHub Release](https://github.com/johnnycube/poctos/releases);
  [Obtainium](../install/#obtainium) can follow them. F-Droid follows once the repository is public; Google Play is not part of 1.0.

What comes in which version, and what is not planned, is on the [Roadmap](../roadmap/) page.
