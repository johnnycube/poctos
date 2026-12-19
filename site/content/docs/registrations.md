---
title: Read-only and admin registrations
description: Add the same Talos cluster to poctos twice, with an os:reader certificate for browsing and an operator or admin one for reboots and shutdowns.
linkTitle: Read-only and admin
weight: 7
---

Each cluster you add to poctos has exactly one identity: the client certificate in the talosconfig you imported.
There are no several identities per cluster. If you want more safety than the [write window](../writes/) gives you,
add the same cluster twice:

- a **read-only registration** for everyday browsing: a talosconfig with an `os:reader` certificate,
- an **admin registration** that you use only for changes: a talosconfig with an `os:operator` or `os:admin`
  certificate.

### Two names to tell them apart

A cluster in poctos has the name of its context in the talosconfig, and poctos cannot rename it. Files that `talosctl`
makes for one cluster usually carry the same context name. So before you import a file, open it in a text editor and
change the name in both places where it stands:

```
context: homelab-admin
contexts:
    homelab-admin:
```

Leave everything below it as it is. Without this the two entries have the same name; on Home you can still tell them
apart by the role under it.

## What each one does

| | Read-only registration | Admin registration |
| --- | --- | --- |
| Everyday use | Yes: machines, services, etcd, logs | No |
| Writes | The machine refuses every one, and poctos offers none | Allowed by the machine, and still behind poctos's [write window](../writes/) |
| Lost phone | Read access only, logs included; no secret resources | The key can change the machines |

The machine enforces the **Writes** row of that table, not the app. Talos reads the role from the certificate on every
call to its API and refuses what the role does not allow, whatever poctos does. An `os:reader` certificate cannot
reboot or shut down a machine, and a bug in the app or a tap by mistake cannot change that. poctos does not even
offer the writes for it: the machine's Actions say "This certificate's role, os:reader, may not reboot or shut
down." and show no way to open a write window.

The admin registration gets nothing extra from poctos. A reboot or shutdown from it needs an open write window, the
confirmation that names the machine, and the etcd quorum check, as for any cluster, and it is entered in the action
log. The window belongs to one cluster in the list: opening it for the admin registration leaves the read-only one
as it is. The quorum check does see across registrations: it counts the writes this phone sent to the cluster through
every entry with the same CA, so a second import of the same cluster counts ([Reboot, shut down](../writes/)).

## Two registrations of the same server

A write gets the strictest friction of every registration that points to the same server, so the read-only
registration can never become a weaker way to write. poctos counts two registrations as the same server when they
share the CA or the host of an endpoint, whatever its port. Today poctos asks the same for every cluster: type the
hostname to reboot or to shut down. So nothing changes for you yet; the rule holds as soon as a registration could ask less.

Each registration keeps its own name in the sheet and its own 10-minute write window. Importing a cluster again adds a
second registration; the review notes a cluster with the same name and CA that is already in the app.

## Create a read-only talosconfig

With the admin talosconfig of the cluster on your computer, let the cluster issue a reader certificate into a new
file:

```
talosctl config new poctos-talosconfig --roles os:reader
```

`talosctl` asks a control plane node to sign the new certificate, so the command needs an admin talosconfig and a
control plane node as its target: add `-n <address>`, or `--talosconfig <file>` for an admin talosconfig that is not
your current one. `--roles` takes `os:reader`, `os:operator` or `os:admin`; without it the certificate is `os:admin`.
`--crt-ttl` sets how long the certificate is valid (one year by default). The roles are described in the
[Talos documentation on RBAC](https://docs.siderolabs.com/talos/latest/security/rbac).

Check that `poctos-talosconfig` has the context you expect, copy it to the phone and [add the cluster](../add-cluster/).
The review shows **read-only (os:reader)** for it. Delete the file from the phone and from your computer when it is
imported.

For the admin registration, create a second file the same way with `--roles os:operator` (reboot and shutdown, which
are all poctos does) or import your admin talosconfig, and expect the warning of the review. The key of that registration can change
machines: remove the registration from the phone ([Add a cluster](../add-cluster/#after-the-import)) when you no longer
need it.
