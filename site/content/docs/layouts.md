---
title: Phones and tablets
description: "How poctos lays out clusters and machines on a phone, a foldable and a tablet: the dock, the rail with its breadcrumb, two panes, and large text."
weight: 10
---

poctos keeps two values in view: the **cluster** and the **machine**. The layout follows the window size, not the
device: split screen, folding and resizing switch between the layouts and keep your place.

## On a phone: the dock

At the bottom of the screen, where your thumb is, the dock shows from left to right:

- **Home**, the list of your clusters,
- the **cluster** chip, with its role marker (a lock for a read-only certificate),
- the **machine** chip, while a machine is open.

Tap the cluster chip or the machine chip to go back to the cluster's machines. Back always returns from a machine to
the member list.

## Medium windows

On a foldable or a phone in landscape the dock stays. (A phone in landscape with large text is different, see
[Large text](#large-text).) The member list takes a little under half of the screen and
shows its rows; the rest says what opens there until you choose a machine. The machine then opens in its place, so the
list does not move, and the open machine is marked. To sort, tap **Sort** above the rows; see [Members](../members/).

{{< screenshot src="feature-machines/members-and-placeholder/medium-dark.png" alt="A foldable with the member list on the left and, on the right, an empty pane with a machine icon that says: No machine open. Choose a machine in the list to see its status, services, etcd and logs here." caption="The member list on a foldable, no machine open yet" >}}

## Tablets: rail and breadcrumb

On large windows a rail on the left holds Home, your clusters and **Add cluster**; a cluster in the rail is one tap
away. A breadcrumb on top shows the open cluster and machine, and stays empty until you open one.

The member list is a table with a header you can sort by, beside a pane that says what opens there: Status, Hostname,
Role and Addresses on a tablet, and Version too on a wide desktop window. The machine opens beside the list, as on medium
windows, and where it has the room it reads in two columns: status, version, memory and load on the left, services and
etcd on the right. Each column scrolls on its own. The list beside it shows its rows, or a table where the list still
has the room, as on a larger tablet or a desktop window.

{{< screenshot src="feature-machines/members-and-machine/expanded-dark.png" alt="A tablet with the member list on the left, talos-worker-2 marked, and the machine talos-worker-2 on the right in two columns: status, version, memory and load beside the services" caption="The machine beside the member list" >}}

{{< screenshot src="feature-shell/home/expanded-dark.png" alt="Tablet layout: a rail with Home, the clusters basement, garage-admin and homelab, and Add cluster; the cluster list with role advice, certificate expiry and endpoints" caption="The rail on a tablet" >}}

A log opens beside its machine in the same way: the machine moves to the left, with the row of the open log marked,
and the log takes the right. Back returns to the machine beside the member list. A machine's disks, mounts and
network open beside it the same way.

{{< screenshot src="feature-logs/logs-pane-expanded/expanded-dark.png" alt="The log of etcd at the width of the pane beside its machine on a tablet: paused, a line to a row, and a button for 3 new lines" caption="A log as it shows beside its machine" >}}

Rotating, resizing and split screen keep the open machine, the sort of the list and its scroll position. With a
keyboard, Tab goes from the list to the machine beside it; see [Keyboard and mouse](../keyboard/).

## Large text

poctos follows the system's font size. When a title no longer fits beside its buttons, it moves below them, and the
buttons wrap when they do not fit side by side; when a row's text would get too narrow beside **Remove**, the button
moves below the text. Hostnames, addresses and service
names wrap onto more lines instead of being cut; in the dock and the rail a name gets two lines, and in the dock the
machine moves below the cluster when the two do not fit side by side. Icons grow with the text. A dialog's text scrolls so its buttons can always be reached. A
long failure or message shows its first lines and **Show all**. Tables and the machine's two columns need more room as
the text grows: at twice the size a foldable shows the member list as rows and the machine in one column.

A phone held sideways with large text has little height. poctos then shows one screen at a time with the rail at the side,
and the title and the buttons scroll away with the content. In a log a button at the top right brings them back.

## Light and dark

poctos follows the system's light or dark setting.
