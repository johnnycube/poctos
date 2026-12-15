---
title: Add a cluster
description: Create a read-only talosconfig with talosctl and import it into poctos from a file, the clipboard or a QR code. Omni and endpoints behind a proxy.
weight: 2
---

poctos reads a talosconfig, the file `talosctl` uses. Each context you choose becomes one cluster in the app. Its
client certificate and key go into the [vault](../app-lock/); the talosconfig itself is not kept or sent anywhere.

Open **Add a cluster** from Home, from **Import a talosconfig** on an empty Home, or from the **+** in the rail on a
tablet.

## Create a read-only talosconfig

For everything but its two writes poctos only reads, so a certificate with the `os:reader` role is all it needs,
and the safest one to keep on a phone; with it, poctos offers no writes at all. A lost phone with an `os:reader` key can read machine state, but cannot reboot, reset or reconfigure
anything, and cannot read secrets.

With your admin talosconfig on your computer, let the cluster issue a reader certificate into a new file:

```
talosctl config new poctos-talosconfig --roles os:reader
```

`talosctl` asks a control plane node to sign the new certificate, so the command needs an admin talosconfig and a
control plane node as its target: add `-n <address>` if your context names none. The new certificate is valid for one
year by default; `--crt-ttl` sets another lifetime. When it expires, create and import a new one.

Copy `poctos-talosconfig` to the phone, import it as below, and then delete the file from the phone again. poctos does
not need it after the import. Or show it as a QR code on your computer and scan it: see
[Scan a QR code](#scan-a-qr-code).

An `os:operator` or `os:admin` talosconfig can be imported too, after a visible warning. With it poctos can
reboot or shut down a machine, each only inside a write window and after a confirmation (see
[Reboot, shut down](../writes/)), and the key on the phone could do more. To keep both, add the cluster twice, once
with each key: see [Read-only and admin registrations](../registrations/).

## Three sources

| Source | What happens |
| --- | --- |
| **Open file** | You choose the file in the system picker. poctos reads it once, read-only, and keeps no copy. Files larger than 256 KiB, and files that are not UTF-8 text, are refused. See [Open a file](#open-a-file). |
| **Paste from clipboard** | poctos reads the talosconfig from the clipboard and clears the clipboard right away, because the talosconfig holds a private key. |
| **Scan a QR code** | poctos asks for the camera when you choose this source, and uses it only for this scan. See [Scan a QR code](#scan-a-qr-code). |

Only one picker or scanner opens at a time: a second tap while one is open does nothing. Whichever source you use, the
same talosconfig gives the same contexts, the same role advice and the same review.
If the text is not a talosconfig, the screen says so and names the line where reading stopped.

{{< screenshot src="feature-clusters/add-source/compact-dark.png" alt="Add a Talos cluster: the advice to use a read-only certificate with the talosctl config new command, and the buttons Open file, Paste from clipboard and Scan a QR code" caption="The first step: the source" >}}

## Open a file

While the file picker is open, poctos is in the background and locks as usual, after a minute or at once when the
screen goes off. A file you pick then waits for your unlock; poctos reads it after the unlock, once, and shows
**Reading the talosconfig** until it has it. If poctos locks while it reads, it stops, drops what it had read and says
so after the next unlock: open the file again. A file that has not arrived after 30 seconds, from an app that fetches
it over the network for example, is given up with its own sentence: try again, or save the file on the phone first.
An app that never answers at all still keeps one of poctos's two reads after that, until it answers or poctos ends.
With two such files, **Open file** says that two files opened earlier have not arrived yet. Paste the talosconfig
instead, or close poctos completely: swipe it away from the recent apps, and open it again. Back or Home is not
enough, as Android keeps poctos running in the background.

## Scan a QR code

A QR code of a talosconfig is its private key in another form. Anyone who takes a picture of it can use the key
until the certificate expires. Talos cannot revoke a single certificate.

- Put only a read-only talosconfig in a QR code:
  `talosctl config new poctos-talosconfig --roles os:reader`.
- Show the code in a terminal on your own computer, without writing an image file:
  `qrencode -t ansiutf8 -r poctos-talosconfig`. Make the terminal large enough to show the code whole: for a cluster
  made with Talos 1.15 that is about 85 lines of 169 columns, so make its font smaller.
- If it does not fit, write a picture instead, `qrencode -l L -s 8 -o poctos-qr.png -r poctos-talosconfig`, show it in
  an image viewer, and delete it right after the scan: the picture is the key.
- Show it only where nobody else can see it: not during a screen share, a video call or a remote desktop session,
  and not where a camera or another person can see your screen.
- Do not keep it as an image, print it, or send it in a chat.
- Scan it with poctos only. The camera app, Google Lens and other scanners may keep the picture or send it to a
  server.
- Close the code as soon as poctos has read it. Delete `poctos-talosconfig` from your computer if you made it only
  for the phone.
- If someone may have seen the code, treat the key as lost: rotate the cluster's CA, or at least never use a
  read-only key for more than reading.

A QR code holds about 2.9 KB at most. One read-only context fits, also one of a cluster made with Talos 1.15, whose
keys are larger (about 2.3 KB). A talosconfig with several contexts or an RSA key does not; import that one as a file.
poctos reads one QR code with the talosconfig as plain text: a talosconfig split over several codes, or compressed
first, is refused with that reason.

Tap **Scan a QR code**. On a phone without a camera the screen says so and asks nothing. The first time, Android asks
whether poctos may use the camera. Fill the picture with the code, then move slowly closer: a large code is read at
some distances and not at others.
poctos reads it on the phone, without a network, and closes the camera at once. No picture is saved, and the
scanner window is hidden from screenshots like every poctos window. The contexts step then begins with
**Scanned. Close the QR code now.** From there the import is the same as for a file.

If you refuse the camera once, the screen says so; choose **Scan a QR code** again to be asked once more. After the
second refusal Android no longer asks: the screen then offers **Open settings**, which opens poctos's own page in the
phone's settings, where you can allow the camera under its permissions. Once you allow it, the refusals are forgotten.
The other sources work without the camera. Turning the screen off or a lock closes the scanner and lets go of the
camera. Leaving poctos with Home does too, a few seconds later, when Android stops the scanner. A code read in the
moment poctos locks is dropped, so scan it again after the unlock.

A QR code that holds no talosconfig, such as a link or a Wi-Fi code, is refused without showing what it holds.

An `os:operator` or `os:admin` talosconfig from a QR code is imported like one from a file, after the same warning.
Such a key should not be shown on a screen at all: import it as a file, or better, use a read-only key.

{{< screenshot src="feature-clusters/add-contexts-scanned/compact-dark.png" alt="Choose contexts after a scan: the line Scanned. Close the QR code now. above the context homelab, read-only" caption="After a scan, close the code" >}}

## Choose contexts

Next, poctos lists every context of the talosconfig with its role advice and endpoints. The current context is
chosen already when it can be imported; otherwise the only one that can. Choose the contexts you want, then tap
**Review**. **Start over** goes back to the source.

A context that cannot work says why and cannot be chosen:

- it has no endpoints, or an endpoint or node that is not a valid address,
- it has no CA, or a CA that cannot be read,
- it has no client certificate, or one that cannot be read,
- it has no private key, or one that is not an unencrypted Ed25519, ECDSA or RSA key,
- the private key does not belong to the certificate,
- the certificate was not issued by the context's CA, so Talos would refuse it.
- it signs in through Omni, names a cluster for Omni to route to, or signs in another way than with a client
  certificate: see [Omni](#omni).

{{< screenshot src="feature-clusters/add-contexts/compact-dark.png" alt="Choose contexts: four contexts, homelab chosen as read-only, edge-admin can reset the cluster, old-laptop blocked because its private key does not belong to the certificate, basement can change machines with an expired certificate" caption="Choose contexts" >}}

## Review before import

Before anything is stored, the review shows each chosen context:

- the role advice and the roles of the certificate,
- the endpoints, and the nodes, or "none: the endpoint answers" when the context names no node; under an endpoint
  written as a URL, the address poctos connects to (see [Endpoints behind a proxy](#endpoints-behind-a-proxy)); each
  whole, on as many lines as it takes, at any font size,
- the full SHA-256 fingerprint of the cluster CA,
- the certificate's subject, the date it is valid until, and the key type.

poctos trusts only this CA for the cluster's connections. If you know its fingerprint, compare it now. Then tap
the import button, for example **Import 1 cluster**.

The review also shows what does not block the import: a certificate that has expired or is not valid yet (check the
phone's clock), and a cluster with the same name and CA that is already in the app. Importing it again adds a second
one.

### Role advice

poctos reads the Talos roles from the certificate and says what the key could do:

| Roles | Shown |
| --- | --- |
| only `os:reader` | **read-only (os:reader)**, with a lock: recommended |
| `os:operator`, `os:etcd:backup`, `os:meta:writer` or `os:content-library:writer` | **can change machines**, with a warning |
| `os:admin` or `os:impersonator` | **admin: can reset the cluster**, with a warning; still importable |
| a role poctos does not know | **unknown role, may do more**, with a warning; still importable |
| none of these | **no role that can read**: every call will be refused |

The same words appear on Home and on the cluster chip, so you always see what the key on the phone could do.

A certificate that only writes or impersonates, without `os:reader`, `os:operator` or `os:admin`, cannot read. The
review then also says that Talos will refuse what poctos reads. Add `os:reader` to the certificate.

A role name is free text in a certificate, so poctos shows an odd one with care. A name with a comma or a blank in it
stands in quotes, a blank you would not see shows as its code (`‹U+0020›`), and a long list ends with "and 36 more", never
hiding a role of Talos. Talos ignores blanks around a role, so poctos warns about ` os:admin` as it does about
`os:admin`, but does not reboot or shut down a machine with it. A certificate with a line break in a role name is
refused.

{{< screenshot src="feature-clusters/add-review-mixed/compact-dark.png" alt="Review of three contexts: an admin certificate with a warning, an operator certificate that has expired and duplicates a cluster already in the app, and a certificate without a Talos role" caption="The review warns before an admin or operator key is stored" >}}

## Omni

A talosconfig from Omni reaches the cluster through Omni and signs in with Omni's own keys, which a browser login
registers, not with a client certificate. poctos connects to the machines directly, with the client certificate of a
talosconfig and its CA as the only trust, so it cannot use such a context. The import shows it with one reason, and
it cannot be chosen:

> This context signs in through Omni, with Omni's own keys instead of a client certificate. poctos connects to the
> machines directly and needs a talosconfig with a client certificate. Ask the Omni admin for one, or use a cluster
> you reach directly.

The other contexts of the same file import as usual. A context with a client certificate that still names a cluster
for Omni to route to is refused with its own reason, as poctos routes nothing through Omni:

> This context names an Omni cluster to route through. poctos connects to the machines directly, so it cannot use
> this context. Ask for a talosconfig without Omni routing.

A context that signs in with a user name and password, or in a way poctos does not know, has a reason of its own too:
"This context signs in without a client certificate. poctos needs a talosconfig with a CA, a client certificate and
its key." Signing in through Omni comes after 1.0 or never; see the [Roadmap](../roadmap/#not-planned).

{{< screenshot src="feature-clusters/add-contexts-omni/compact-dark.png" alt="Choose contexts: example-omni-cluster with its Omni URL cannot be chosen and says that it signs in through Omni and that poctos needs a talosconfig with a client certificate; homelab beside it is chosen" caption="An Omni context says why it cannot be imported" >}}

## Endpoints behind a proxy

An endpoint does not have to be a node: a load balancer, a port forward or a virtual IP in front of the nodes works,
as long as it passes the TCP connection through to apid. The mutual TLS then runs from the phone to the node, and
nothing in between can read it. Two things must hold:

- **The node's certificate names the address.** Talos puts each node's own addresses and `machine.certSANs` into
  apid's certificate. For a DNS name or an address in front of the nodes, add it to `machine.certSANs`; no reboot is
  needed, for example with
  `talosctl -n <node> patch mc --mode no-reboot --patch '{"machine":{"certSANs":["talos.example"]}}'` for each node. Otherwise poctos says that the endpoint's certificate does not name it, and which names it has; see
  [Troubleshooting](../troubleshooting/#the-endpoints-certificate-does-not-name-).
- **Nothing ends TLS on the way.** A proxy or load balancer that ends TLS itself cannot pass on the client
  certificate; poctos then says that the endpoint does not speak TLS 1.3, or that it cannot be reached.

An endpoint written as a URL goes where `talosctl` sends it: `https://talos.example` to port 443,
`https://talos.example:50000` to the port it names, and `talos.example` without `https://` to apid's port 50000. The
review says under such an endpoint which address poctos connects to, and Home shows that address for it.

{{< screenshot src="feature-clusters/add-review-url-endpoint/compact-dark.png" alt="Review of the context behind-proxy: under the endpoint https://talos.example.invalid it says that poctos connects to talos.example.invalid:443 because a URL without a port goes to 443, as with talosctl, not to apid's 50000; under https://[2001:db8:20::11]:50000/ that poctos connects to [2001:db8:20::11]:50000" caption="The review says where an endpoint written as a URL goes" >}}

**After an update from poctos 0.3.0 or older:** these versions connected to `https://talos.example` on port 50000. A
cluster imported then with such an endpoint now connects to port 443, and Home shows it as `talos.example:443`. If apid
answers on 50000 there, as it does unless something in front of it listens on 443, import the talosconfig again with the
endpoint written as `https://talos.example:50000` or as `talos.example`, then remove the old cluster.

poctos also follows the phone's proxy, if your network or you set one (a Wi-Fi proxy or a proxy configuration
file): see [Security](/security/#server-trust).

## After the import

When you import one context, poctos opens that cluster's [members](../members/) right away; several go to Home.
Home lists every cluster with its role advice, its endpoints and the date its certificate expires. From 30 days
before the client certificate of the talosconfig ends, and from 90 days before its CA ends, the row warns with the
date; once it has ended, it shows a failure with the date. Right after the app starts, the certificate line can take a
moment to appear: poctos says nothing about the certificate until it has checked both.

To remove a cluster, tap **Manage** on Home: every cluster then shows **Remove**. Tap it and confirm. poctos deletes
the cluster and its client certificate and key from the phone. The cluster itself is not touched. **Done**, or Back,
returns Home to its normal list, where a tap opens a cluster.

{{< screenshot src="feature-shell/home-managing/compact-dark.png" alt="Home while managing: the title with Done and Add cluster, and the clusters basement, edge-admin and homelab, each with a Remove button" caption="Manage shows Remove on every cluster" >}}

## What is stored

| Where | What |
| --- | --- |
| The vault | The client certificate and its private key |
| The encrypted database | Name, endpoints, nodes, the CA and its fingerprint, the roles, the certificate's expiry and the key type |
| Nowhere | The talosconfig as a whole, and every context you did not choose |

Both halves are stored, or neither: when one fails, poctos removes the other. Should Android end poctos in between, it
removes the key that has no cluster after the next unlock.

If poctos locks while it imports several clusters, the first step of the import says after the unlock which are stored
and which are not. Import the talosconfig again and choose only those that are missing.

The talosconfig is held in memory during the import only. poctos forgets it when the app locks or when you leave the
import. A file you pick while the app locks behind the file picker is read only after the unlock, and its bytes are
overwritten once read. A scanned code is kept only while the app is unlocked; the camera picture is never stored.
