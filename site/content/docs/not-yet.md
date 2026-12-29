---
title: What poctos does not do yet
description: "What poctos cannot do: no upgrade, reset or config change of a Talos machine, no sign-in through Omni, Android only. And what was tested, and how."
linkTitle: Not yet
weight: 17
---

## What is not in poctos {{< version >}}

- **No writes but two:** reboot and shutdown of one machine, behind a write window (see [Writes](../writes/)). No
  upgrade, no reset, no change to the machine config, no force, no power cycle, and no write to several machines at once.
- **No write that would cost etcd its quorum,** as far as poctos can tell from what the nodes answer. It refuses to reboot
  or shut down the only control plane node, or one that etcd needs for its quorum.
- **No export of your clusters.** On a new phone you import your talosconfigs again.
- **No export of the action log.** The machine shows its last write; the log itself stays in the app.
- **No Kubernetes view.** That is [pock8s](https://pock8s.johanneskueber.com), poctos's sibling. The member list can
  [open the same cluster there](../members/#open-in-pock8s).
- **No sign-in through Omni.** poctos needs a talosconfig with a client certificate (see [Omni](../add-cluster/#omni)).
- **Android only.** There is no iOS, desktop or web app.
- **Not on F-Droid.** poctos is on [GitHub Releases](https://github.com/johnnycube/poctos/releases) and on Google Play.

What may come later, and what is not planned, is on the [Roadmap](../roadmap/).

## What was tested, and how

Automated tests run before every release. Beside them, this was tried by hand up to December 2026:

- **On a phone with Android 17, with a signed release:** an update kept the clusters. Unlock by fingerprint and by PIN. The
  links of the About screen. The QR code of a cluster made with Talos 1.15, read by the camera. The first screen after a
  cold start came in half a second (the median of 20 starts).
- **On throwaway virtual machines with Talos 1.14.8:** 20 reboots and several shutdowns of a worker, sent and followed by
  poctos's own code, but not from the app on a phone.
- **On a real tablet, by the maintainer, with 0.8.1:** the app as a whole. With 1.1.2, on a Samsung tablet: nothing lies
  under the taskbar.
- **1.0.0 itself:** the minified check on an emulator before the tag; on the maintainer's phone after the release.
- **On Android emulators:** the import, reading, the lock, TalkBack, large fonts and the tablet layout.
- **New in 1.1, on an emulator with Android 17 before the release:** the demo cluster from adding it to removing it, with a reboot and a
  shutdown, also in airplane mode, and parts of it with TalkBack and with a large font. And in a release build the sentence for a device that
  keeps keys in software only.

Release builds refuse to keep the vault's key in software. So the unlock on the phone also shows that its key sits in
secure hardware. Which kind of hardware was not checked.

These have not been tried yet:

- the demo cluster on a phone,
- the [settings](../settings/) of 1.1 on any device: automated tests cover them,
- a reboot or a shutdown sent from the app on a phone to a real machine,
- phones other than that one,
- TalkBack and a hardware keyboard on a real phone or tablet,
- **Open in pock8s** between the two released apps on a phone, from GitHub or from Google Play,
- a keyboard app that keeps its own clipboard history,
- an update through [Obtainium](../install/#obtainium). An earlier signed release, 0.6.0, was installed with it on a phone.
