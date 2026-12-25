---
title: Reboot, shut down
description: "Reboot or shut down one Talos machine from Android with poctos: the role it needs, the 10 minute write window, and the confirmation by name."
linkTitle: Writes
weight: 7
---

poctos can reboot and shut down one machine at a time, and nothing else: no upgrade, no reset, no change to the
machine config, no force and no power cycle. Each of the two is possible only inside a write window you opened with
your fingerprint or screen lock, only with a certificate whose Talos role allows it, and only after a
confirmation that names the machine. With an `os:reader` certificate poctos stays a read-only browser. To browse with
a certificate that cannot write and keep a second one for changes, see
[Read-only and admin registrations](../registrations/).

poctos asks the same for every cluster: each write needs an open write window and the typed hostname, and no setting
turns either off.

## What the role allows

poctos reads the roles from the organizations of the client certificate when you add the cluster.

| Role | Reboot | Shut down |
| --- | --- | --- |
| `os:reader` | no | no |
| `os:operator` | yes | yes |
| `os:admin` | yes | yes |

A certificate that allows neither says why in place, "This certificate's role, os:reader, may not reboot or shut
down.", and shows no way to open a write window. The machine
is the authority: if it refuses anyway, poctos shows its reason.

## The write window

The **Actions** section of the machine screen, below **Logs**, shows the two writes disabled until a window is open, with
**Open write window**. Tap it and the system asks for your fingerprint, face or screen lock, at that moment and for
this purpose: that you unlocked poctos a minute ago does not count. If poctos locks while the system asks, the question
closes and no window opens.

The window is for this cluster only and lasts 10 minutes. The cluster chip shows the time left in place of its role
marker, with a power symbol, and the machine's Actions say it in words with **Close write window**. The window closes:

- when its 10 minutes are up, also while the phone sleeps,
- at once when poctos goes to the background, even for a moment,
- when poctos locks,
- when you remove the cluster,
- when you tap **Close write window**.

There is one window per cluster: a window open for one cluster does not let you write to another.

A lock also closes an open sheet, with the hostname you typed in it. When the 10 minutes run out or poctos goes to the
background, an open sheet stays, but it sends nothing: confirming it says **Not sent**.

Closing stops new writes. A write already sent goes on; poctos never takes one back. A new start of the app has no
window open.

{{< screenshot src="feature-machines/write-actions-open/compact-dark.png" alt="Actions of talos-worker-2: Write window open, 9:12 left, Close write window, and the buttons Reboot and Shut down" caption="The Actions with an open write window" >}}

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

To confirm, type the hostname exactly as the sheet and the machine list show it, with its domain if it has one
(`talos-worker-2.lan`). Until then the button does nothing. **Keep running** is always on the left and the confirming
button on the right. The confirming button takes a tap only once it has stood still for a moment, so a tap that lands while the
on-screen keyboard moves the sheet does nothing.

- **Reboot**: the machine's pods stop and it restarts; it is usually back in a few minutes.
- **Shut down**: the machine stays off until someone powers it on, at the machine, its BMC or its hypervisor.

Every sheet starts with an empty field: the name stays while you turn the phone, and is gone once the sheet closes,
poctos locks or Android ends it. If another window comes up while you hold Enter or Space on the button, nothing is
sent; press again. poctos asks the keyboard not to learn the name, as pock8s does for its typed confirmations. That is a
request: what a keyboard does with it is its own choice, and it may still show suggestions.

On a control plane node poctos first counts what etcd keeps while this node is away. It asks every control plane
node for its etcd status and its machine status, and reads etcd's member list. A member counts only when it answers
as a voting member that follows a leader and its machine is running; learners do not vote. When enough remain for
etcd's quorum, the sheet says so: "etcd keeps 4 of 5 voting members and needs 3." When none may fail on top, it says that first: "While
this node is away, no other control plane node may fail, or etcd and the Kubernetes API stop. etcd keeps 2 of 3 voting
members and needs 2."

A control plane node that poctos sent a reboot or a shutdown in the last 15 minutes does not count until it is back.
Talos takes the write at once and then works through it: a reboot first stops the pods and services, a shutdown
first cordons and drains the Kubernetes node, and all that time the node answers as if nothing happened. So for a
rolling reboot of the control plane, wait until the node before is back, running with a healthy etcd, then reboot
the next; poctos refuses the next one until then. poctos takes a node as back only after it saw it go away, in the
progress view after the write or when it checked etcd for the next one; if it did not, the 15 minutes have to pass. A worker is never counted: etcd does not run there, so a worker
can be rebooted even while etcd has lost its quorum.

poctos knows only the writes it sent itself, from this phone, to this cluster (also through a second import of the
same cluster, or one you removed since). It does not see a reboot from `talosctl` or from another phone or app: after one
of those, wait until the machine is back yourself. It counts the 15 minutes on the phone's clock,
so a clock that jumps forward ends them early.

poctos refuses, with the reason and nothing to confirm:

- a write that would leave etcd without its quorum, for example rebooting a second control plane node of three
  while the third is down,
- a write to the only control plane node,
- a write to a control plane node when poctos cannot read the machines or etcd's members, or cannot tell which etcd
  member the node is, so it cannot tell.

Bring the other control plane nodes back first, or use `talosctl`. poctos counts again right before the write leaves,
and sends nothing if a member went down, or was sent a write, in the meantime.

{{< screenshot src="feature-machines/write-sheet-control-plane/compact-dark.png" alt="Reboot machine sheet for talos-cp-2 of homelab: the consequence in words, the cluster and certificate role, the warning that no other control plane node may fail while this one is away, the field for the hostname, and the button Reboot talos-cp-2 beside Keep running" caption="Rebooting a control plane node" >}}

{{< screenshot src="feature-machines/write-sheet-quorum/compact-dark.png" alt="Shut down machine sheet for talos-cp-2, refused: without talos-cp-2, 1 of etcd's 3 voting members answered with a leader, and its quorum needs 2. Bring the other control plane nodes back first. No button to confirm" caption="A write etcd would not survive is refused" >}}

## After the write

The sheet closes into a progress view before the call starts, so one confirmation sends one write. The view names the
action, the machine and the cluster.

poctos sends a machine one write at a time. Until it has seen how the last one ended, the machine's actions are
disabled and say which write was sent, how long ago, and for how many minutes more at most. That holds after you closed
the progress view, in a second import of the same cluster, and after poctos was closed and started again.
**Show progress** opens the view of that write. The actions are free once poctos has seen the machine back, and at the
latest 10 minutes after the machine took the write. There is no way to send sooner. A machine that does not answer frees
nothing: a phone without network sees the same.

poctos knows a machine by its address or its hostname within the cluster; either is enough. If an address goes to another
machine in those minutes, that machine waits too, and two nodes with the same name in one cluster hold each other.
After a restart of poctos, a machine that was already back may stay held until the 10 minutes are over. A write from
`talosctl` or another phone is not seen. If the phone's clock is set forward while poctos is closed, the wait ends
early. If it is set back, the 10 minutes can start anew each time poctos starts.

Of two control plane nodes confirmed at the same moment on one phone, the second is judged with the first one away, and is
not sent if etcd would lose its quorum.

A write ends in one of these ways, each shown as such:

- **Started.** The machine accepted it. poctos then looks at the machine's status every 3 seconds and shows each step
  it saw: going down, no answer, as expected while it restarts, booting, and running and ready again. It counts as back once it has been ready for 15
  seconds without a break, since a machine that just started can be ready for a moment and then not. After a shutdown,
  poctos says the machine is probably off once it got no answer for 30 seconds, and keeps looking until 10 minutes
  have passed. After 10 minutes without the end, poctos says the machine is not back yet and keeps looking while the
  progress view is open. If the machine at the address is ready by then but gives another name, or none, poctos says that
  "talos-worker-2 may not be back" and stops checking. A shutdown that never got an answer from the machine stops there instead, with
  "talos-worker-2 could not be reached; it may be off". "No restart seen yet" means poctos never saw the machine
  leave: a quick reboot can fall between two looks. It also says so when no look got an answer during the restart, and the
  machine then waits out the 10 minutes before it takes another write.
- **Refused.** "talos-worker-2 refused the reboot. Nothing happened.", and the machine's reason.
- **Outcome unknown.** The answer never came, or the connection closed while the write was on its way. poctos cannot
  tell whether the machine received it, says so with its own symbol, a question mark in a broken circle, and keeps
  looking at the machine so you can see what it does. There is no retry button.
- **Not sent.** An earlier write to this machine has not ended, the window closed, the app locked, the connection could not be opened, the machine at the address
  answered as another machine or not at all right before the write left, or etcd could no longer be shown to keep
  its quorum, and poctos says that nothing was sent. poctos checks right before each endpoint is tried that the write
  goes to an endpoint of the cluster you confirmed, over a connection that trusts exactly that cluster's certificate
  authority. If it would go elsewhere, because the cluster's endpoints or its certificate authority changed since you
  confirmed, poctos says "The write would have gone to another server than the one you confirmed. Open the cluster
  and confirm again." and the action log names it `SERVER_CHANGED`. If poctos locked or went to the background, the
  window closed, or the confirmation ran out (it holds for 15 seconds) while poctos prepared the write or tried the
  next endpoint, poctos says "The reboot was not sent: the app locked or went to the background, the write window
  closed, or the confirmation ran out before it went out." and the action log names it `LAPSED`. Confirm again to
  send it.

Following is a read: it goes on after the window closed, pauses while poctos is locked and continues after you unlock.

{{< screenshot src="feature-machines/write-progress-unknown/compact-dark.png" alt="Outcome unknown: poctos cannot tell whether talos-worker-2 received the reboot. Check it before you try again. Below it the machine is out of reach" caption="An unknown outcome has no retry" >}}

## The action log

poctos keeps a log of its writes in its encrypted database, on the phone only: a row right before the call, with the
time, the cluster, the fingerprint of its certificate authority, the certificate's roles, the machine and the action, and
a row with its outcome after it. The rows stay when you remove the cluster. The fingerprint tells poctos that a
cluster you import again is the same one, so a write from before still counts there. A write that was confirmed but
not sent gets one row that says why. The log keeps its newest 5,000 rows and cannot be changed by the app; a write
without an outcome row, because the app was stopped in the middle, counts as unknown.

The machine's Actions show the last write sent to it and how long ago that was, or an earlier one whose outcome is still unknown; a write that was
not sent does not count. When its outcome is unknown, the next sheet for that machine says so
first, "poctos does not know whether the last reboot, 41 days ago, reached talos-worker-2. Check the machine before you send
another.", and confirming it acknowledges that. The same goes for a write sent through another import of the cluster. There is no export yet.

## Not in poctos

Upgrading a machine is not part of poctos: an upgrade can go wrong in more ways than a reboot (the installer image of an
Image Factory schematic, a skipped minor release, a downgrade), and it needs more experience first. Use `talosctl upgrade`. Force, a staged upgrade, the
power-cycle reboot and a write that etcd would not survive are not part of it either. See the
[Roadmap](../roadmap/).
