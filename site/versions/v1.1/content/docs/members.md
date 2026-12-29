---
title: Members
description: "The machines of a Talos cluster in poctos: where the list comes from, the status of each, the cluster's health, sorting, and the way to pock8s."
weight: 4
---

Tap a cluster on Home, or the cluster chip, to see its machines.

## Where the list comes from

poctos asks the first node of your talosconfig for the cluster's members, the list that Talos's cluster discovery keeps (the
same list `talosctl get members` shows). Every node has that list. If the first one cannot be reached, answers with an error or
an empty list, as a machine that just started may, or says nothing for 3 seconds, poctos asks the next node of the talosconfig, up to five of them, and at last the endpoint itself. When the
talosconfig names no node, it asks the endpoint alone. After 20 seconds it stops waiting, and the screen names whom it asked, or
shows the error if one of them answered with one. A node that refuses your certificate or its role ends the search: the others would
refuse it too. So does an endpoint whose own certificate does not fit the cluster.

Control plane nodes come first, then the workers, each group by hostname.

If every node asked answers and none lists a machine, the screen says **No machines found**: cluster discovery may be turned off in the
machine config; turn it on, then tap **Refresh**. If the node refuses to list them, the screen says **No permission to
list the machines**, with the warning sign: reading them needs the `os:reader` role, which reads everything poctos
shows. Under it are the node's own words and **Retry**, for when you imported a talosconfig with that role meanwhile.
Any other failure shows what went wrong and the action that can help. **Refresh** and **Retry** show that they are
asking until the answer comes.

If a refresh fails while machines are listed, they stay. A line under the title says that the last refresh failed, the failure
stands above the machines, and each machine says what it answered last, for example **Last answer: Ready**, until it has
answered again.

{{< screenshot src="feature-machines/members-refresh-failed/compact-dark.png" alt="The member list after a refresh that failed: under the title The last refresh failed. The machines show their last answers, then the failure with Retry, and each machine with its last answer behind a question mark, for example Last answer: Ready" caption="A refresh that failed never looks like a healthy cluster" >}}

{{< screenshot src="feature-machines/members-empty/compact-dark.png" alt="The member list of a cluster without machines: a cluster icon, No machines found, a sentence that cluster discovery may be turned off in the machine config, and a Refresh button" caption="A cluster whose discovery lists no machines" >}}

## One row per machine

Each row shows the hostname, the role (control plane or worker), the address and the OS version, for example
`Talos (v1.14.7)`. Below it is that machine's own status. poctos asks every machine at once, so each row fills in on
its own:

- **Asking**, with a spinner, until the machine answers,
- the machine's state, for example **Ready**, or a warning with the first unmet condition, such as
  `nodeReady: kubelet is not healthy`,
- or the failure of that one node, for example **Cannot be reached or verified** or **No answer in time**. Tap the row for the
  whole message.

A machine that discovery lists without a usable address and with an empty or unusual hostname says **This machine has no name poctos
can ask.** It stays in the list, but poctos can show nothing else of it, and offers no reboot or shutdown.

A node that fails never hides the others. Status is never shown by colour alone: every state has its own glyph and
word, from the same six states as pock8s (Ready, Progressing, Warning, Failed, Suspended, Unknown). A machine that
boots, installs, upgrades or reboots shows as progressing; one in maintenance mode, without a configuration, as
suspended.

Tap a row to open the [machine](../machine/).

## Above the machines

Above the rows the list says what it found about the cluster as a whole. It scrolls away with the list.

- **Certificates.** When the client certificate of your talosconfig ends within 30 days, or its CA within 90 days, a
  warning says on which day, for example "The client certificate of this cluster expires on 2026-12-20. Get a new talosconfig before
  then." Once it has ended, the warning becomes a failure with the date. The dates come from the talosconfig you
  imported; poctos asks no node for them. The certificates of the machines are not checked: the `os:reader` role may
  not read them. Home shows the same notices on the cluster's row. The notice stays when the list cannot be loaded,
  since an expired certificate is often why.
- **Entries poctos leaves out.** When `endpoints` or `nodes` of the stored talosconfig has an entry that does not name one machine,
  such as `10.0.0.2,10.0.0.3`, or an endpoint that is no full address, such as `10.1`, a warning names it. poctos uses the other
  entries. Write one entry per machine, import the talosconfig again and remove the old cluster.
- **Version skew.** When the machines run more than one Talos version, one warning names each version and how many
  machines run it, for example "The machines run more than one Talos version: v1.14.6 on 1, v1.14.7 on 4." Every
  difference counts, a patch release too: it is normal during an upgrade and worth seeing when it lasts. The versions
  are those discovery reports.
- **Cluster health.** One state for the whole cluster, how many machines are ready and how many etcd members are healthy.
  Below it is a line for each thing that is not right, the worst first; after three, **Show all** shows the rest. See
  [Cluster health](#cluster-health).
- **Kubernetes API.** Where the cluster's Kubernetes API is, and the way to it in pock8s: see
  [Open in pock8s](#open-in-pock8s).

{{< screenshot src="feature-machines/members-notices/compact-dark.png" alt="The member list of a cluster with a certificate that expires soon, two Talos versions and a health warning, above its machines" caption="What the list says about the cluster" >}}

{{< screenshot src="feature-machines/members/compact-dark.png" alt="Machines of a cluster: talos-cp-1 and talos-cp-2 Ready, talos-cp-3 cannot be reached, talos-worker-1 Asking, talos-worker-2 with the warning nodeReady: kubelet is not healthy" caption="Each row has its own answer" >}}

## Cluster health

These are the lines you may see:

- **A machine is not ready,** with its first reason, or it cannot be reached.
- **An etcd member is not healthy,** with its alarm. An alarm is etcd's for the whole cluster, so every member shows it. It
  does not mean that the quorum is lost. `NOSPACE` means that etcd refuses writes, so Kubernetes stops changing until space is
  freed.
- **An etcd member has no leader at the moment.** An ordinary election looks like this for a second or two, so it shows as
  unknown.
- **etcd has lost its quorum:** for 10 seconds or more no voting member that answers has had a leader. When some control
  plane nodes did not answer, poctos says that the quorum is most likely lost.
- **The quorum cannot be judged,** because no voting member answers.
- **An etcd member that discovery does not show,** such as a machine that was wiped without leaving etcd.
- **No control plane node in discovery,** so etcd could not be judged.
- **A part could not be asked,** for example because the certificate's roles do not allow it.

A line about one machine has an arrow at its end: tap it to open that machine.

With any of these the cluster does not count as healthy. While machines are still being asked, the health shows as
progressing and says how many are left. When the list itself cannot be loaded, the rows stay, each with its last answer, and
the health is not shown.

How poctos judges it:

- It uses only the answers it reads anyway: each machine's status, the etcd status of every control plane node, and the
  etcd member list from the first control plane node that answers. It does not run the checks of `talosctl health`, which
  need more rights than `os:reader`.
- Your phone may be the one that is cut off, so poctos judges the quorum from the members it can reach. One voting member
  that reports a leader is enough. A learner does not count.
- The 10 seconds fit etcd's default timing, which Talos keeps. If you changed the election timeout
  (`cluster.etcd.extraArgs`), an ordinary election can take longer.
- It pairs a machine with its etcd member by address, as etcd can keep an old name after a rename.

## Open in pock8s

[pock8s](https://pock8s.johanneskueber.com) is the sibling app for the Kubernetes side of the same cluster. Below the
cluster's health the list shows the address of the cluster's Kubernetes API. With pock8s on the phone, **Open in
pock8s** hands it that address and nothing else: no name, no credential, nothing about Talos. pock8s answers nothing.

poctos checks who signed pock8s first. It accepts pock8s from GitHub, signed by its developer, and pock8s from Google Play, signed by Google
with its keys for pock8s, and no other. On Android 16 and older, though, poctos 1.1.1 accepts only the one from
GitHub, because it does not know the key that Google signs with for these versions. The next version of poctos is to accept it there too. poctos 1.1.0 and older
accept only the one from GitHub everywhere.

pock8s takes an address from another app since its version 0.4.0. With an older pock8s the list says that this
version of pock8s cannot be told which cluster to open, and **Open pock8s** starts it as its icon does; choose the
cluster there.

In a pock8s that takes it, the address waits for pock8s's own unlock and for at most a minute. pock8s compares it with
the server of each of its clusters: one match opens; several give a choice; none shows a notice that names the address,
and nothing is opened or added. pock8s asks first, naming the cluster, unless the tap brought a locked pock8s to the
front and you unlocked it for this without leaving pock8s in between; it asks too while it shows an edit, a shell or a
sign-in. It reads only an `https://` address of a host name or IP address, with or without a port, and none on the
phone itself. pock8s's guide, "Open from another app", has the details.

What you may see:

- **Cluster endpoint**, with the address `talosctl kubeconfig` writes, as a control plane node names it. The
  `os:reader` role is enough.
- **An API server of the cluster; its endpoint is not known**, when the node does not name the endpoint, or names one
  that only works on the node itself. The address is then the API server of the control plane node that answered.
  Your pock8s may know the cluster by another address, such as a load balancer's.
- **Kubernetes address unknown**, when neither is there, no control plane node can be reached, or the node answered
  with an error. **Open pock8s** then opens pock8s without an address.
- **pock8s, the Kubernetes app of the same developer, is not installed.**
- **The installed pock8s is not signed by its developer.** On Android 16 and older poctos 1.1.1 says this of pock8s from Google Play too,
  by mistake. Otherwise it is neither pock8s from GitHub nor from Google Play: another app uses pock8s's name. poctos sends it nothing and
  does not open it. If it did not come from Google Play, remove it, and install pock8s from its own releases.

poctos asks the cluster for the address when you open the list and after an unlock, and on **Refresh** while the address
is unknown; not every 30 seconds. Until it has the answer, the block shows grey lines in the address's place. Which pock8s
is on the phone it checks at every refresh, and again when you tap. While poctos is locked, nothing is sent.

{{< screenshot src="feature-machines/members-bridge/compact-dark.png" alt="The member list of a healthy cluster: below the cluster health the heading Kubernetes API, the line Cluster endpoint with https://k8s.homelab.example:6443, and the action Open in pock8s, then the machines" caption="The way to the same cluster in pock8s" >}}

## On a tablet: a table

Where the list has the room, as on a tablet or a foldable held open, the machines are a table with the columns
**Status**, **Hostname**, **Role** and **Addresses**, and **Version** on the widest windows. The header stays at the
top while the rows scroll. Each status keeps its
glyph and its word or reason, and a long one wraps in its cell. Tap a row to open the machine.

{{< screenshot src="feature-machines/members/expanded-dark.png" alt="Machines as a table with the columns Status, Hostname, Role, Addresses and Version: talos-cp-1 and talos-cp-2 Ready, talos-cp-3 cannot be reached, talos-worker-1 Asking, talos-worker-2 with the warning nodeReady: kubelet is not healthy" caption="The member list on a tablet" >}}

With a machine open beside the list, the list goes back to its rows when it has too little room for the columns, and
so it does with very large text. See [Phones and tablets](../layouts/).

## Sort

The list starts in Talos's order: control plane first, then the workers, each by hostname. To sort by another column,
tap its header; tap it again to turn the order around. The sorted column shows a chevron. On a phone, tap **Sort** above
the list and choose the column; the chosen one says its direction, and choosing it again turns the order around. After a
new sort the list shows its top.

Sorting by status puts the machines that need attention first: failed, warning, progressing, unknown, suspended, then
ready, and the machines that have not answered yet last. Numbers sort by their value, so `talos-worker-2` comes before
`talos-worker-10` and `10.20.0.9` before `10.20.0.11`. The order stays when you rotate the device or resize the
window, and when the app starts again: poctos keeps each cluster's sort in its encrypted database, with the cluster
and removed with it. It keeps only the column and the direction, nothing about the machines.

## With a keyboard or a screen reader

A screen reader announces each column header with the way the list is sorted, and reads a row as one sentence,
hostname and status first: "talos-worker-2, Warning: nodeReady: kubelet is not healthy, worker, 10.20.0.22, Talos
(v1.14.7)". With a keyboard, Tab goes from the buttons at the top through the headers into the rows, and the arrow
keys move from row to row; they stop at the first and the last row. Enter opens the
machine. The rows of a phone's list are read the same way.
