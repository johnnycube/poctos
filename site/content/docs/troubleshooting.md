---
title: Troubleshooting and FAQ
description: "What the messages of poctos mean and what to do: a node that cannot be reached, a missing TLS 1.3, a refused certificate, no machines found."
linkTitle: Troubleshooting
weight: 15
---

## "The node cannot be reached, or its certificate is not from the cluster CA."

In the member list the same failure is **Cannot be reached or verified**.

poctos could not complete a connection to the machine. Either it is not reachable from the phone, or the machine
presented a certificate that the CA of your talosconfig did not sign, and poctos never trusts any other CA.

- Check that the phone reaches the endpoint on its port, 50000 unless the talosconfig names another, and 443 for an
  endpoint written as `https://talos.example`: the same Wi-Fi, or the VPN that carries the cluster's network, turned on.
- Home shows the address poctos connects to. If it ends in `:443` but your machines answer on 50000, write the endpoint in
  the talosconfig as `talos.example`, import it again, and remove the old cluster.
- On Android 17, check [local network access](../local-network/).
- Check that the talosconfig belongs to this cluster. A cluster that was recreated has a new CA, and a talosconfig
  of the old one cannot connect. Import a talosconfig of the new cluster.

Only that node's row or screen shows the failure; the other machines still answer. Pull down to refresh, or tap
**Retry** where it is offered, after you fixed the cause.

## "The endpoint does not speak TLS 1.3, which every Talos node speaks, …"

The full text: "The endpoint does not speak TLS 1.3, which every Talos node speaks, so something other than the node answers
there: a proxy or load balancer that ends TLS, a firewall that inspects TLS, or another service on that address and
port. Check the endpoints of the talosconfig, or try another network."

Something answered at the endpoint, but only in TLS 1.2 or older. poctos speaks TLS 1.3 alone, as Talos does, so the
answer did not come from a Talos node. Asking again fails the same way until the endpoint or the network changes.

- Check the endpoints of the talosconfig (`talosctl config info` shows them). Each must be a Talos node's address on
  the Talos API port, 50000 unless you changed it.
- If the endpoint is a proxy or load balancer, let it pass TCP through to the nodes (TLS passthrough) instead of
  ending TLS itself. The Talos API needs mutual TLS from the phone to the node, so nothing in between may terminate
  it.
- On a company, school or hotel network, a firewall may inspect TLS and answer in its place. Try another network,
  such as mobile data or the VPN that carries the cluster's network.
- If the endpoint itself was wrong, import a corrected talosconfig and remove the old cluster.

With several endpoints, poctos tries the next one first; you see this failure only when none of them answered.
Pull down to refresh, or tap **Retry**, after you fixed the cause. **Every 30 s** stops asking only when every
endpoint of the cluster answers this way; while another one is just out of reach, it goes on asking.

## "The endpoint's certificate does not name …"

The full text: "The endpoint's certificate does not name talos.example. Add the name to machine.certSANs; no reboot is
needed. The certificate names …", with the name poctos connected to and the names the certificate has.

The endpoint answered with a certificate of your cluster's CA, so a node of the cluster is behind it, but that
certificate does not name the address you connect to. Talos puts each node's own addresses and `machine.certSANs` into
it. An endpoint at a DNS name, a load balancer, a port forward or a virtual IP needs its name or address in
`machine.certSANs`. Add it with your admin talosconfig, on each node behind the endpoint; no reboot is needed:

```
talosctl -n <node> patch mc --mode no-reboot --patch '{"machine":{"certSANs":["talos.example"]}}'
```

Or use one of the names the message lists as the endpoint, and import the talosconfig again. Nothing was sent to the
node. With several endpoints, poctos tries the next one first. Asking again fails the same way, so **Every 30 s**
pauses when every endpoint of the cluster answers this way; then pull down to refresh, or tap **Retry**, after you
added the name.

{{< screenshot src="feature-machines/members-name-mismatch/compact-dark.png" alt="The member list failed: the endpoint's certificate does not name k8s-lb.example.invalid; add the name to machine.certSANs, no reboot is needed; the certificate names talos-cp-1, 10.20.0.11, fd00:20::11, 127.0.0.1 and ::1; a Retry button" caption="A name missing from the node's certificate" >}}

## Endpoints behind a proxy or load balancer

A load balancer, port forward or virtual IP in front of the nodes works when it passes TCP through to apid on the nodes
and its name is in `machine.certSANs` (above). One that ends TLS itself cannot: the client certificate must reach the
node. Then poctos says that the endpoint does not speak TLS 1.3, or that it cannot be reached. An endpoint written as
`https://talos.example` goes to port 443, as with `talosctl`; write `https://talos.example:50000` or `talos.example` for
apid's port. See [Endpoints behind a proxy](../add-cluster/#endpoints-behind-a-proxy).

poctos follows the phone's proxy, a Wi-Fi proxy or a proxy configuration file, as `talosctl` follows `HTTPS_PROXY`.
If a cluster is reachable without it but not through it, the proxy may refuse the connection or ask for a password,
which poctos cannot give: the cluster then cannot be reached. Turn the proxy off for that network, or exempt the
cluster's addresses from it.

## "poctos cannot connect to this cluster: none of its endpoints is a hostname or a full address."

The message ends with the first endpoint as it is in the talosconfig you imported. Either no machine can have it, such as `cp..lab` or
`10.0.0.256`, or it is an address in a short form, such as `10.1`, which the system may read as another address than is written.
poctos leaves such an endpoint out, connects through the others, and a warning above the machines names it. This message means that no
other is left. Correct the endpoints in the talosconfig, import it again ([Add a cluster](../add-cluster/)) and remove the old cluster.
Your other clusters are not affected.

## A talosconfig from Omni cannot be imported

Its contexts sign in through Omni with Omni's own keys, not with a client certificate, so poctos refuses them with
that reason. Ask the Omni admin for a talosconfig with a client certificate that reaches the machines directly, or use
a cluster you reach directly. A context with a client certificate that names a cluster for Omni to route to is
refused too, as poctos routes nothing through Omni: ask for a talosconfig without Omni routing. See
[Omni](../add-cluster/#omni).

## "The node did not answer in time."

The machine did not answer within 10 seconds; in the member list this is **No answer in time**. It may be busy or restarting: refresh
later. A network that drops the packets looks the same, so check the Wi-Fi, or the VPN that carries the cluster's network, too.

## "poctos asked … and the cluster's endpoint for the list of machines. None of them answered."

poctos asks the nodes of your talosconfig one after the other for the list, and at last the endpoint itself. If one of them
answers with an error, you see that error instead. Here none of them could be reached, so the phone most likely does not reach the cluster's network. The sentence after it is the failure of the first node:
see the sections above.

## "This machine has no name poctos can ask."

poctos names a machine by its address, or else by its hostname. Cluster discovery lists no usable address for this one, and its
hostname is empty or has a comma, a space or a character outside ASCII, such as `ö`. Check the machine's network and its hostname in
the machine config. The other machines are not affected.

## "The certificate's roles do not allow this: …"

Talos refused one call for the roles in your certificate. Only the part of the screen that made this call shows the
message. A certificate without a Talos role is refused everywhere; the import warns about that as "no role that can
read". Create a talosconfig with `os:reader`, see [Add a cluster](../add-cluster/#create-a-read-only-talosconfig).

## "The node rejected the client certificate."

The machine did not accept your client certificate. Create a new talosconfig, import it, and remove the old cluster.
Asking again is refused the same way, so **Every 30 s** pauses until a refresh by hand gets an answer.

## The certificate has expired

Home shows "Certificate expired on …" on the cluster's row, and the member list "The client certificate of this
cluster expired on …". Every call is refused until you import a new one. From 30 days before, they warn with the date:
"Certificate expires on …" on Home, "The client certificate of this cluster expires on …" on the list. The same goes
for the CA of the talosconfig ("CA expires on …", "The CA of this cluster expires on …"), from 90 days before: a new
CA means new certificates for every machine, which takes longer. When the talosconfig holds
two CAs, as during a CA rotation, the date is the later one's: the talosconfig works as long as one of them is valid.
Talos client certificates from `talosctl config new` are valid for one year by default. Create a new one with your
admin talosconfig, import it, and remove the old cluster from Home.

## "etcd lists … as a voting member, but discovery does not show it."

The member list of etcd names a member that is not among the machines discovery reports: often a control plane node
that was wiped or replaced without leaving etcd first. Its vote still counts towards the quorum, so one more lost
member may stop etcd. With an admin talosconfig, check `talosctl etcd members` and remove the member that is gone with
`talosctl etcd remove-member`.

## "This machine's Talos version does not have …"

The machine runs a Talos version that does not have this resource, so poctos cannot show its disks, mounts or network
there. The rest of the machine still shows. Upgrading the machine brings it; nothing is wrong with your certificate.

The import also warns about a certificate that is not valid yet. Then check the phone's clock.

## "poctos needs local network access to reach clusters on your LAN"

You are on Android 17 and the machine is on your local network. Tap **Grant access**, or **Open settings** if Android
no longer asks. See [Local network access](../local-network/).

## "Discovery lists no machines."

poctos takes the member list from Talos's cluster discovery. If discovery is turned off in the machine config, the
list is empty. poctos says so only when every node it asked, and the endpoint, answered with an empty
list. If one of them failed, you see that failure instead.

## A context of my talosconfig cannot be chosen

The import names the reason, for example a key that does not belong to the certificate, an encrypted key, or a
certificate that the context's CA did not issue. See [Add a cluster](../add-cluster/#choose-contexts).

## "This device keeps keys in software only."

poctos protects your credentials with a key in the secure hardware of the phone, and this device has none that Android can
use. A release of poctos cannot run there. Neither another try nor a reset helps, so poctos offers no reset. Nothing was
deleted. Use another device.

The Android emulator is such a device. Builds from source in debug mode accept it and warn about it on the lock screen.

## poctos does not work without a screen lock

The vault key needs a screen lock (PIN, pattern or password). Set one in Android's settings, then open poctos.

## "The stored credentials can no longer be decrypted"

Android invalidated the vault key, usually because the screen lock was removed. Tap **Reset vault**, then import your
talosconfigs again. See [Lock and vault](../app-lock/#when-the-screen-lock-is-removed).

## "Unlock failed. Try again first."

The Android Keystore or Android's prompt reported an error. Most pass: tap **Unlock** again, and restart the phone if it stays so.
Tap **Reset vault** only if it keeps failing. It removes your clusters and their keys from the phone. See
[When the vault or the cluster list does not open](../app-lock/#when-the-vault-or-the-cluster-list-does-not-open).

## "Too many tries."

Android takes no more fingerprints for now. Wait a minute, or lock the phone and unlock it with your PIN, pattern or password.
Then tap **Unlock**. Your clusters are not affected.

## "poctos could not read or write its vault just now."

The phone's storage gave an error, for example because it is full. The error deleted nothing. Free some space and tap **Unlock** again.

## "The vault is damaged, or its key was replaced."

Try **Unlock** once more. If the message stays, tap **Reset vault** and import your talosconfigs again.

## "poctos cannot read the client key of this cluster."

What the vault holds for this one cluster is missing or damaged. Trying again does not help, and your other clusters are not
affected. Remove the cluster ([After the import](../add-cluster/#after-the-import)) and import its talosconfig again.

## "The cluster list did not open"

The database with your clusters could not be opened after the unlock. Tap **Try again**, and restart the phone if it stays so.
If only **Try again** is there and never helps, clear poctos's storage in Android's settings and import your talosconfigs again.
If poctos says that it cannot read its database, look for an update of poctos first. **Start over** removes
all clusters from the phone, so you import your talosconfigs again.

## "Your cluster list was lost"

Android lost the key of the database that holds the list, so nothing can read it any more. Your clusters themselves are not
touched. Tap **OK** and import your talosconfigs again.

## Can I reboot or upgrade a machine?

Reboot and shut down, yes, with an `os:operator` or `os:admin` certificate, inside a write window: see
[Reboot, shut down](../writes/). Upgrades are not in poctos; use
`talosctl upgrade`. Reset, configuration changes and anything else are not in {{< version >}}; see
[What poctos does not do yet](../not-yet/).

## Does poctos send data anywhere?

Only to the Talos machines you import. See the [privacy policy](/privacy/).
