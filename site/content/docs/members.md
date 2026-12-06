---
title: Members
weight: 3
---

Tap a cluster on Home, or the cluster chip, to see its machines.

## Where the list comes from

poctos asks the cluster's first node for its members, the list that Talos's cluster discovery keeps (the same list
`talosctl get members` shows). When the talosconfig names no node, it asks the endpoint. Control plane nodes come
first, then the workers, each group by hostname.

If discovery lists no machines, the screen asks whether cluster discovery is turned off in the machine config.

## One row per machine

Each row shows the hostname, the role (control plane or worker), the address and the OS version, for example
`Talos (v1.14.7)`. Below it is that machine's own status. poctos asks every machine at once, so each row fills in on
its own:

- **Asking**, with a spinner, until the machine answers,
- the machine's state, for example **Ready**, or a warning with the first unmet condition, such as
  `nodeReady: kubelet is not healthy`,
- or the failure of that one node, for example "The node cannot be reached, or its certificate is not from the
  cluster CA."

A node that fails never hides the others. Status is never shown by colour alone: every state has its own glyph and
word, from the same six states as pock8s (Ready, Progressing, Warning, Failed, Suspended, Unknown). A machine that
boots, installs, upgrades or reboots shows as progressing; one in maintenance mode, without a configuration, as
suspended.

Tap a row to open the [machine](../machine/).

{{< screenshot src="feature-machines/members/compact-dark.png" alt="Machines of a cluster: talos-cp-1 and talos-cp-2 Ready, talos-cp-3 cannot be reached, talos-worker-1 Asking, talos-worker-2 with the warning nodeReady: kubelet is not healthy" caption="Each row has its own answer" >}}

## Wider windows

On medium and expanded windows the machine opens beside the list, and its row stays marked. See
[Phones and tablets](../layouts/).
