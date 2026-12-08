---
title: A machine
weight: 4
---

The machine screen shows one Talos node. Its title is the hostname, with the role and the address below it. A
hostname that does not fit beside the refresh actions moves below them and wraps, so it is shown whole. Only a name
of more than 256 characters is shortened, with the number of characters left out; and at a very large font size a
name that needs more than ten lines ends in an ellipsis.

On a tablet the machine reads in two columns: status, version, memory and load on the left, services and etcd on the
right, each scrolling on its own. Where it has less room, beside the member list on a foldable for example, it is one
column. See [Phones and tablets](../layouts/).

Each section is its own call to the machine, with its own answer or failure. A call that fails, for example because
the certificate's roles do not allow it or because a service does not answer in time, shows its failure in its
section; the other sections still show. Every call has a 10 second timeout.

## Status

The machine's stage and whether it is ready: **Running and ready**, or the stage it is in, such as booting,
installing, upgrading, rebooting, or maintenance. A running machine that is not ready lists the conditions it is
**Waiting for**, with their reasons.

## Version

The Talos version tag, the architecture, the platform (for example `metal`) and the short SHA of the build.

## Memory and load

Memory in use of the total, as a bar and with the percentage in words, for example "2.1 GiB of 4.0 GiB used (53 %)".
Below it the load averages over 1, 5 and 15 minutes.

## Services

Every system service the node reports, such as `apid`, `containerd`, `etcd`, `kubelet`, `machined` and `trustd`,
with its state. Unhealthy services come first, with the message of their health check; then the rest by name. A
service that has a failing health check or is in the `Failed` state is failed; `Running` is healthy; a one-shot
service that has `Finished` counts as suspended, not as failed. Tap a service to follow its log; see
[Logs](../logs/).

## Logs

**Kernel log** opens the machine's kernel messages, as `talosctl dmesg` shows them. See [Logs](../logs/).

## etcd

Only on control plane nodes; poctos never asks a worker for etcd.

- This member's status: whether it leads, follows the leader (named by its member ID), or is a learner that is still
  catching up,
- the database size and how much of it is in use,
- the raft index and term,
- alarms, such as `NOSPACE`, as a warning,
- the member list, with this node marked.

{{< screenshot src="feature-machines/machine-control-plane/compact-dark.png" alt="Machine talos-cp-2: Running and ready, v1.14.7 amd64 metal, 2.1 GiB of 4.0 GiB used, load averages, eight running services, etcd Ready with this member following 1a2b3c00, database size, raft index and term, and three members" caption="A healthy control plane node" >}}

{{< screenshot src="feature-machines/machine-worker-trouble/compact-dark.png" alt="Machine talos-worker-2: a warning waiting for nodeReady because kubelet is not healthy, memory refused because the certificate's roles do not allow it, kubelet failed with its health check message on top of the services" caption="A worker in trouble: each part answers or fails on its own" >}}

## Text from the machine

Hostnames, service messages, conditions and etcd alarms come from the machine and are treated as untrusted: they are
drawn as plain text, never as markup or links. A long message folds to a few lines, with **Show all** to read the
rest. Invisible and control characters are shown as visible markers, and right-to-left text cannot reorder the row
around it, so a name cannot pretend to be another one.

## Refresh

Pull down, tap the refresh button, or turn on **Every 30 s**. See [Refresh](../refresh/).
