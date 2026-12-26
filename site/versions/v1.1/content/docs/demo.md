---
title: Try the demo cluster
description: "Look at poctos without a Talos cluster: a demo of six made-up machines inside the app, with no certificate, no key and no network."
linkTitle: Demo cluster
weight: 2
---

No Talos cluster at hand? poctos has a demo cluster of six made-up machines. It is inside the app: no
certificate, no key and no network, and nothing is sent anywhere.

## Add it

1. [Install poctos](../install/) and unlock it.
2. On a Home without clusters, tap **Try the demo cluster**. It is also at the end of the first step of **Add cluster**.

The demo opens at once. poctos offers it only while you do not have it, and never adds it by itself.

{{< screenshot src="feature-shell/home-empty/compact-dark.png" alt="Home of poctos without a cluster: the buttons Add cluster and Try the demo cluster" caption="Home without a cluster" >}}

## What you can do in it

- Look at the [machines](../members/): three control plane machines and three workers. `demo-worker-3` is in trouble, so you can see
  how poctos shows that.
- Open a [machine](../machine/) with its services, disks, mounts, network and etcd, and follow its [logs](../logs/).
- [Reboot or shut down](../writes/) a machine. poctos asks for the same steps as on a real one: the write window with your
  fingerprint or screen lock, and the hostname, typed. No machine is touched. A rebooted machine is back after about half a minute, and one
  you shut down after three minutes; a real machine stays off.

There is no Kubernetes behind the demo, so **Open in pock8s** is not there.

## How you know that it is the demo

The word **Demo** stands beside its name, and above its screens "Demo: made-up machines. Nothing is sent." The confirmation of a
reboot or shutdown says it too, and the one of a shutdown that the machine starts again by itself. A cluster of your own that you call "demo" does not have these.

## Remove it

Tap **Manage** on Home and remove it as any cluster. What you did in the demo is not kept: its machines and its last writes start
anew when the app does.

When you have a cluster, go on with [Add a cluster](../add-cluster/).
