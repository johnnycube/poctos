---
title: A machine
description: "What poctos shows of one Talos machine: stage, version, memory and load, services, disks, mounts, network and etcd, each with its own answer."
weight: 4
---

The machine screen shows one Talos node. Its title is the hostname, with the role and the address below it. A
hostname that does not fit beside the refresh actions moves below them and wraps, so it is shown whole. Only a name
of more than 256 characters is shortened, with the number of characters left out; and at a very large font size a
name that needs more than ten lines ends in an ellipsis.

On a phone everything is in one column, in this order: status, services, etcd, memory and load, version, storage and network,
logs, actions. On a tablet there are two columns, with services and etcd on the right, and each scrolls on its own. When you turn
the device, the section you were reading stays. Where there is less room, beside the member list on a foldable for example, it is one column. See
[Phones and tablets](../layouts/).

Each section is its own call to the machine, with its own answer or failure. A call that fails, for example because
the certificate's roles do not allow it or because a service does not answer in time, shows its failure in its
section; the other sections still show. Every call has a 10 second timeout. When nothing of a machine answers, as while it is
off, the screen says so once, with what to check and **Retry**; only the logs and the actions stay below it.

{{< screenshot src="feature-machines/machine-down/compact-dark.png" alt="Machine talos-cp-1 that does not answer: one message that the node cannot be reached or its certificate is not from the cluster CA, with the advice to check the machine and this phone's Wi-Fi or VPN, a Retry button, and below it the kernel log" caption="A machine that does not answer" >}}

## Status

The machine's stage and whether it is ready: **Running and ready**, or the stage it is in, such as booting,
installing, upgrading, rebooting, or maintenance. A running machine that is not ready lists the conditions it is
**Waiting for**, with their reasons.

## Services

Every system service the node reports, such as `apid`, `containerd`, `etcd`, `kubelet`, `machined` and `trustd`,
with its state. Unhealthy services come first, with the message of their health check; then the rest by name. A
service that has a failing health check or is in the `Failed` state is failed; `Running` is healthy; a one-shot
service that has `Finished` counts as suspended, not as failed. Tap a service to follow its log; see
[Logs](../logs/).

## etcd

Only on control plane nodes; poctos never asks a worker for etcd.

- This member's status: whether it leads, follows the leader (named by its member ID), or is a learner that is still
  catching up; a member that has no leader at the moment, during an election or when it is cut off from the others,
  shows as unknown,
- the database size and how much of it is in use,
- the raft index and term,
- alarms, such as `NOSPACE`, as a warning,
- the member list, with this node marked.

{{< screenshot src="feature-machines/machine-control-plane/compact-dark.png" alt="Machine talos-cp-2: Running and ready, nine running services, etcd Ready with this member following 1a2b3c00, database size, raft index and term, and three members, 2.1 GiB of 4.0 GiB used, load averages, v1.14.7 amd64 metal, then Disks, Mounts, Network and the kernel log" caption="A healthy control plane node" >}}

{{< screenshot src="feature-machines/machine-worker-trouble/compact-dark.png" alt="Machine talos-worker-2: a warning waiting for nodeReady because kubelet is not healthy, kubelet failed with its health check message on top of the services, and below them memory refused because the certificate's roles do not allow it" caption="A worker in trouble: each part answers or fails on its own" >}}

## Memory and load

Memory in use of the total, as a bar and with the percentage in words, for example "2.1 GiB of 4.0 GiB used (53 %)".
Below it the load averages over 1, 5 and 15 minutes.

## Version

The Talos version tag, the architecture, the platform (for example `metal`) and the short SHA of the build.

## Storage and network

**Disks**, **Mounts** and **Network** each open on their own screen, as a log does: a node with many pods has a
network link and a mount for each, which would make the machine screen endless on a phone, and poctos asks for them
only when you open them. On a tablet or a foldable the screen opens beside its machine; opening another one, or a log,
replaces it, so Back always returns to the machine. Each row names the `talosctl` command whose answer it shows.

- **Disks**, as `talosctl get disks` shows them: the device, such as `/dev/nvme0n1`, its size in decimal units as on
  its label, the transport (`nvme`, `sata`, `usb`, `virtio`), the model and the serial number, and whether it is
  read-only, rotational or an optical drive. A machine in a container has none, and says so.
- **Mounts**, the mount statuses of `talosctl get mountstatus`: where each is mounted, then the source, the filesystem
  and the volume, and whether it is read-only or encrypted.
- **Network**, as `talosctl get links` and `talosctl get addresses` show them. Each link with its state by glyph and
  word, its hardware type in words, such as Ethernet, Loopback or IPv6-in-IPv4 tunnel, and its kind (`bridge`,
  `vxlan`), its hardware address, its MTU and its speed. Then each address with its link and its scope. Links and
  addresses are asked apart: if one is refused, the other still shows. On a tablet they stand in two columns.

A link that is **Up** is ready. **Down**, **Lower layer down** and **Not present** are a warning only where they mean
something is cut off: on a physical port (Ethernet or InfiniBand without a virtual kind) or on a link that carries an
address. Any other link that is down shows as suspended: Talos keeps several tunnel links on every node, such as
`tunl0` and `sit0`, that stay down, and they are not a problem. A loopback or a virtual link that the kernel does not
report on says **State unknown**.

Each list shows its first 500 items and then says how many more there are; `talosctl get` lists them all. A node with
many pods can have thousands of links. A list the node answers with nothing says so and why it can be empty: **No
disks** (a machine in a container has none), **No mounts** or **No addresses** (refresh, or turn on **Every 30 s**, to
ask again once its volumes are mounted or its links have an address), **No links**.

A Talos version that does not have one of these resources yet says so in its place ("This machine's Talos version
does not have …"); everything else on the machine still shows. All of them need only the `os:reader` role.

Each of these screens has its own refresh and its own **Every 30 s**.

{{< screenshot src="feature-machines/area-network/compact-dark.png" alt="Network of talos-worker-2: links cni0 bridge up, eth0 Ethernet up at 1000 Mbit/s, eth1 down, flannel.1 vxlan, lo loopback, sit0 and tunl0 tunnels down, then the addresses with their links and scopes" caption="A machine's network" >}}

{{< screenshot src="feature-machines/area-disks/compact-dark.png" alt="Disks of talos-worker-2: /dev/nvme0n1, 1.0 TB on nvme, a WD Red, and /dev/sda, 500.1 GB on sata, a Samsung SSD, each with its serial" caption="A machine's disks" >}}

## Logs

**Kernel log** opens the machine's kernel messages, as `talosctl dmesg` shows them. See [Logs](../logs/).

## Actions

**Reboot** and **Shut down**, with the write window that each of them needs and the last write to this
machine. With an `os:reader` certificate the section says only that the role may not write. See
[Writes](../writes/).

## Text from the machine

Hostnames, service messages, conditions, etcd alarms, disk models, link and mount names come from the machine, and poctos
does not trust them: they are drawn as plain text, never as markup or links. A long message folds to a few lines, with
**Show all** to read the rest. Invisible and control characters are shown as visible markers, and right-to-left text cannot reorder the row
around it, so a name cannot use them to pass for another one. Letters that only look like others stay as they are.

## Refresh

Pull down, tap the refresh button, or turn on **Every 30 s**. See [Refresh](../refresh/).
