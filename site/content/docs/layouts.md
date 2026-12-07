---
title: Phones and tablets
weight: 8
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

On a foldable or a phone in landscape the dock stays. The member list is a table with a header you can sort by; see
[Members](../members/). The machine opens beside the list, which then shows its rows again, with the open machine
marked.

{{< screenshot src="feature-machines/members/medium-dark.png" alt="The member list on a medium window: a table with the columns Status, Hostname, Role and Addresses, sorted by role" caption="The member list on a foldable" >}}

## Tablets: rail and breadcrumb

On large windows a rail on the left holds Home, your clusters and **+** to add one; a cluster in the rail is one tap
away. A breadcrumb on top shows the open cluster and machine, and stays empty until you open one. The machine opens beside the member list, as on medium
windows.

{{< screenshot src="feature-shell/home/expanded-dark.png" alt="Tablet layout: a rail with Home, the clusters basement, edge-admin and homelab, and a plus button; the cluster list with role advice, certificate expiry and endpoints" caption="The rail on a tablet" >}}

## Large text

poctos follows the system's font size. When a title no longer fits beside its buttons, it moves below them, and the
buttons wrap when they do not fit side by side; when a row's text would get too narrow beside **Remove**, the button
moves below the text. Hostnames, addresses and service
names wrap onto more lines instead of being cut, and a dialog's text scrolls so its buttons can always be reached. A
long failure in a row shows its first lines and **Show all**.

## Light and dark

poctos follows the system's light or dark setting.
