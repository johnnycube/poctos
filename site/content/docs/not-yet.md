---
title: What poctos does not do yet
description: "What poctos cannot do yet: no upgrade, reset or config change of a Talos machine, no sign-in through Omni, no Kubernetes view, Android only."
linkTitle: Not yet
weight: 14
---

poctos {{< version >}} is a read-only browser but for two writes behind a write window. The step-by-step check of
a release build on a real phone is still open. The release code of 0.1.1, 0.2.0, 0.3.0, 0.5.0 and 0.5.1 was checked on
the Android emulator; 0.1.0 has run on a real phone against a real Talos cluster. So that the vault key sits in secure
hardware on a phone is known only indirectly: a release build refuses a key in software. That check is still to
come.

What 0.5.0 and 0.6.0 add and 0.5.1 fixes was checked on a computer and, in part, on an Android emulator. On a phone, the QR
import read a talosconfig with the real camera and showed a real cluster's machines (15 December 2026). Still to be
tried there: **Open in pock8s** between two release builds, a keyboard that keeps its own clipboard history, a
hardware keyboard, and TalkBack. The release notes of [0.5.0](/releases/v0.5.0/), [0.5.1](/releases/v0.5.1/) and
[0.6.0](/releases/v0.6.0/) say for each part what the
emulator showed.

These are not in it:

- **No writes but two:** reboot and shutdown of one machine, behind a write window (see
  [Writes](../writes/)). No upgrade, no reset, no apply config, no force, no power cycle, and no writes to several
  machines at once. Reset and changes to the machine config are not planned.
- **No export of the action log.** The machine shows its last write; the log itself stays in the app.
- **No Kubernetes view.** That is [pock8s](https://pock8s.johanneskueber.com), poctos's sibling for the Kubernetes
  side of the same cluster. The member list can [open it there](../members/#open-in-pock8s): pock8s 0.4.0 and newer
  take the cluster's address from poctos; with an older pock8s, poctos opens pock8s and you choose the cluster.
- **No sign-in through Omni.** A context of an Omni talosconfig, which signs in with Omni's own keys instead of a
  client certificate, is refused with that reason (see [Omni](../add-cluster/#omni)). Use a talosconfig with a client
  certificate. Signing in through Omni comes after 1.0 or never. Endpoints behind a load balancer or port forward work when it passes TCP
  through to the nodes ([Endpoints behind a proxy](../add-cluster/#endpoints-behind-a-proxy)).
- **Android only.** There is no iOS, desktop or web app. The shared code is multiplatform, but the connection to the
  Talos API runs on the JVM for now.
- **No store listing.** The APK is attached to each [GitHub Release](https://github.com/johnnycube/poctos/releases);
  [Obtainium](../install/#obtainium) can follow them. F-Droid follows once the repository is public; Google Play is not part of 1.0.

What comes in which version, and what is not planned, is on the [Roadmap](../roadmap/) page.
