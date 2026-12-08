---
title: Reboot, shut down, upgrade
linkTitle: Writes
weight: 6
---

poctos can reboot, shut down and upgrade one machine at a time, and nothing else: no reset, no change to the machine
config, no force, no staged upgrade and no power cycle. Each of the three is possible only inside a write window you
opened with your fingerprint or screen lock, only with a certificate whose Talos role allows it, and only after a
confirmation that names the machine. With an `os:reader` certificate poctos stays a read-only browser.

Every cluster is treated as production: there is no setting that makes a cluster less careful.

## What the role allows

poctos reads the roles from the organizations of the client certificate when you add the cluster.

| Role | Reboot | Shut down | Upgrade |
| --- | --- | --- | --- |
| `os:reader` | no | no | no |
| `os:operator` | yes | yes | no |
| `os:admin` | yes | yes | yes |

An action the role does not allow says why in place, for example "This certificate's role, os:operator, may not
upgrade." A certificate that allows none of them shows one such line and no way to open a write window. The machine
is the authority: if it refuses anyway, poctos shows its reason.

## The write window

The **Actions** section, at the end of the machine screen, shows the three writes disabled until a window is open, with
**Open write window**. Tap it and the system asks for your fingerprint, face or screen lock, at that moment and for
this purpose: that you unlocked poctos a minute ago does not count.

The window is for this cluster only and lasts 10 minutes. The cluster chip shows the time left in place of its role
marker, with a power symbol, and the machine's Actions say it in words with **Close write window**. The window closes:

- when its 10 minutes are up, also while the phone sleeps,
- at once when poctos goes to the background, even for a moment,
- when poctos locks,
- when you tap **Close write window**.

Closing stops new writes. A write already sent goes on; poctos never takes one back. A new start of the app has no
window open.

{{< screenshot src="feature-machines/write-actions-open/compact-dark.png" alt="Actions of talos-worker-2: Write window open, 9:12 left, Close write window, and the buttons Reboot, Shut down and Upgrade" caption="The Actions with an open write window" >}}

## The confirmation

Before a sheet offers anything to confirm, poctos asks the machine at that address who it is: its own hostname, with
its domain when it has one (`talos-worker-2.lan`), and whether it is a control plane node. The machine list comes
from discovery, and an address can belong to another machine by now. If the machine answers with another name, the
sheet says "The node at 10.20.0.22 says it is talos-cp-1, not talos-worker-2" and offers nothing to confirm; refresh
the machines and open the right one. The same goes for a machine without a hostname, and for one that cannot be
asked. Right before the write leaves, poctos asks again, and sends nothing if the answer changed or did not come. A
hostname with letters beyond plain ASCII is shown as it is, with a note to compare it letter by letter, since some
letters look like others.

Each write opens a sheet that names the cluster, the certificate's role, the machine's hostname, address and type,
and what the write does. The confirming button names the outcome, for example **Reboot talos-worker-2**; the other
one is **Keep running**.

- **Reboot**: hold the button for a second. A tap does nothing. With a keyboard, hold Enter, Space or the D-pad
  centre; a screen reader confirms with its long press. Moving the focus away ends the hold.
- **Shut down**: type the hostname exactly as the sheet and the machine list show it, with its domain if it has one
  (`talos-worker-2.lan`). The sheet says that the machine stays off until someone powers it on, at
  the machine, its BMC or its hypervisor.
- **Upgrade**: type or paste the installer image, then type the hostname. poctos never fills in an image: a machine
  built from an Image Factory schematic needs its own installer, and a plain `ghcr.io/siderolabs/installer` drops its
  system extensions. The sheet shows the release that runs now and warns when the image is older (a downgrade), skips
  a minor release, is the release that already runs, or has a tag poctos cannot read a release from, and names the
  image's source when it is not Sidero Labs (`ghcr.io/siderolabs`) or the Image Factory (`factory.talos.dev`). Right
  above the button it shows the whole image as it will be sent. It warns; it does not refuse.

On a control plane node the sheet also says what etcd keeps while this node is away, from the node's etcd member list:
how many voting members remain, that etcd loses its quorum and the Kubernetes API stops until the node is back, or
that this is the only control plane node. If the list cannot be read, the sheet says so. poctos warns and lets you
decide.

{{< screenshot src="feature-machines/write-sheet-control-plane/compact-dark.png" alt="Reboot machine sheet for talos-cp-2 of homelab: the consequence in words, the cluster and certificate role, the etcd note that 2 of 3 voting members remain, and the hold button Reboot talos-cp-2 beside Keep running" caption="Rebooting a control plane node" >}}

{{< screenshot src="feature-machines/write-sheet-upgrade/compact-dark.png" alt="Upgrade machine sheet for talos-worker-2: running now v1.14.7, the installer image field with ghcr.io/siderolabs/installer:v1.16.0, the warning that it skips a minor release, and the hostname to type" caption="An upgrade warns about the image" >}}

## After the write

The sheet closes into a progress view before the call starts, so one confirmation sends one write. While it is on its
way and while poctos follows it, the machine's actions are disabled. A write ends in one of these ways, each shown as
such:

- **Started.** The machine accepted it. poctos then looks at the machine's status every 3 seconds and shows each step
  it saw: leaving, out of reach, booting, and running and ready again. After an upgrade it reads the release that runs
  and warns when it is not the image's. A machine that was shut down is off once it has been out of reach for 30
  seconds. After 10 minutes (20 for an upgrade) without the end, poctos says the machine is not back yet and keeps
  looking. A shutdown that never got an answer from the machine stops there instead, with "talos-worker-2 could not
  be reached; it may be off". "No restart seen yet" means poctos never saw the machine leave: a quick reboot can fall between two looks.
- **Refused.** The machine's reason, and "Nothing happened."
- **Outcome unknown.** The answer never came, or the connection closed while the write was on its way. poctos cannot
  tell whether the machine received it, says so with its own symbol, a question mark in a broken circle, and keeps
  looking at the machine so you can see what it does. There is no retry button.
- **Not sent.** The window closed, the app locked, the connection could not be opened, or the machine at the address
  answered as another machine or not at all right before the write left, and poctos says that nothing was sent.

Following is a read: it goes on after the window closed, pauses while poctos is locked and continues after you unlock.

{{< screenshot src="feature-machines/write-progress-unknown/compact-dark.png" alt="Outcome unknown: poctos cannot tell whether talos-worker-2 received the reboot. Check it before you try again. Below it the machine is out of reach" caption="An unknown outcome has no retry" >}}

## The action log

poctos keeps a log of its writes in its encrypted database, on the phone only: a row right before the call, with the
time, the cluster, the certificate's roles, the machine, the action and the image of an upgrade, and a row with its
outcome after it. A write that was confirmed but not sent gets one row that says why. The log keeps its newest 5,000
rows and cannot be changed by the app; a write without an outcome row, because the app was stopped in the middle,
counts as unknown.

The machine's Actions show the last write sent to it; a write that was not sent does not count. When its outcome is unknown, the next sheet for that machine says so
first, "poctos does not know whether the last reboot reached talos-worker-2. Check the machine before you send
another.", and confirming it acknowledges that. There is no export yet.
