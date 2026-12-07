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

## On a tablet: a table

Where the list has the room, as on a tablet or a foldable held open, the machines are a table with the columns
**Status**, **Hostname**, **Role** and **Addresses**, and **Version** on the widest windows. Each status keeps its
glyph and its word or reason, and a long one wraps in its cell. Tap a row to open the machine.

{{< screenshot src="feature-machines/members/expanded-dark.png" alt="Machines as a table with the columns Status, Hostname, Role, Addresses and Version: talos-cp-1 and talos-cp-2 Ready, talos-cp-3 cannot be reached, talos-worker-1 Asking, talos-worker-2 with the warning nodeReady: kubelet is not healthy" caption="The member list on a tablet" >}}

With a machine open beside the list, the list goes back to its rows when it has too little room for the columns, and
so it does with very large text. See [Phones and tablets](../layouts/).

## Sort

The list starts in Talos's order: control plane first, then the workers, each by hostname. To sort by another column,
tap its header; tap it again to turn the order around. The sorted column shows a chevron. On a phone, tap **Sort** above
the list and choose the column; the chosen one says its direction, and choosing it again turns the order around.

Sorting by status puts the machines that need attention first: failed, warning, progressing, unknown, suspended, then
ready, and the machines that have not answered yet last. Numbers sort by their value, so `talos-worker-2` comes before
`talos-worker-10` and `10.20.0.9` before `10.20.0.11`. The order stays when you rotate the device or resize the
window; it starts in Talos's order again when the app starts.

## With a keyboard or a screen reader

A screen reader announces each column header with the way the list is sorted, and reads a row as one sentence,
hostname and status first: "talos-worker-2, Warning: nodeReady: kubelet is not healthy, worker, 10.20.0.22, Talos
(v1.14.7)". With a keyboard, Tab goes from the buttons at the top through the headers into the rows, and the arrow
keys move from row to row; they stop at the first and the last row. Enter opens the machine.
