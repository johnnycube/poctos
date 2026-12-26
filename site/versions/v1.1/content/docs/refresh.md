---
title: Refresh
description: "When poctos asks the Talos API again: pull down, the refresh button, every 30 seconds, and after an unlock. What pauses the automatic refresh."
weight: 9
---

The Talos API answers single requests; poctos keeps no stream open but that of a [log](../logs/) you follow. A
screen asks when it opens, and again when you or the app want fresh answers:

- **Pull down** on the member list, the machine screen, or its disks, mounts or network.
- **Tap the refresh button** at the top right of each of them.
- **Every 30 s:** turn it on beside the refresh button. Off, it is an empty box; on, a petrol chip with a check.
  While the screen is open, it asks again every 30 seconds, or once a refresh that takes longer has ended. The
  choice belongs to the screen and survives a rotation, a resize and a lock. It also stays on when you leave the
  machine or the cluster and come back, for as long as the app runs. It keeps asking when a node cannot be reached
  or does not answer in time, since a node that reboots comes back. It pauses only on what asking again does not
  fix: when no endpoint of the cluster speaks TLS 1.3, when the certificate of every endpoint lacks the name poctos
  connects to, when the node refuses the client certificate, for example because it expired (see
  [Troubleshooting](../troubleshooting/)), or when a machine has no name poctos can ask. Every screen follows the same rule: the member list pauses when its list
  failed that way; a machine, or its disks, mounts or network, when it could not be asked at all for that reason, or
  when everything it asked failed that way. The button stays on, and the screen says under its title that **Every 30
  s** is paused until a refresh gets an answer; a refresh by hand still asks.
- **After an unlock** and **after you grant local network access**, every open screen loads again by itself; you do
  not need to retry. A member list, machine or area you open again refreshes at once, so what it showed before is
  never presented as current.

A screen reader hears when the health of the cluster changed, a machine stopped answering or is no longer ready, or a
refresh got no answer or was refused, once each, and when the first load of a screen failed. A refresh you asked for is announced when it takes longer than 400 ms, and when it is
done and changed nothing;
**Every 30 s** is silent as long as nothing changes.

During a refresh the screen keeps showing the previous answers until the new ones replace them; you can read and open
them meanwhile, and a line under the title moves while poctos asks. A short
refresh does not flash a spinner: the activity indicator appears only when an answer takes longer than 400 ms.

When the last answers are a minute old or more, the screen says how old they are under its title, for example "Answers from 12 min
ago". During a refresh of the member list that age stays until every machine has answered or failed, as a machine shows its last status
until then. With **Every 30 s** on, and as long as the cluster answers, you do not see it.

When a refresh of the member list fails, the screen says so under its title, and each machine shows its last answer as such
(see [Members](../members/#where-the-list-comes-from)).

When a refresh of a machine fails, its failure stands at the top, with **Retry**, and the previous answers stay below
it; the failure scrolls with them, so even a long message is shown whole. In two columns it leads the left one.

A locked app shows the lock screen instead, so nothing polls behind it, and a request that is running when the app
locks is cancelled. After you unlock, a screen with **Every 30 s** on loads again and goes on asking every 30
seconds.
