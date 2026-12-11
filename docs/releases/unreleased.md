<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- **A talosconfig from Omni says why it cannot be imported.** Its contexts sign in through Omni with Omni's own keys
  instead of a client certificate. The import used to list "no CA", "no client certificate" and "no private key";
  now it gives the one reason and asks for a talosconfig with a client certificate. The other contexts of the same
  file import as usual. A context with a client certificate that names a cluster for Omni to route to says that
  poctos routes nothing through Omni, and one that signs in with a user name and password says that it signs in
  without a client certificate.
- **An endpoint written as `https://talos.example` goes to port 443**, as `talosctl` sends it;
  `https://talos.example:port` goes to its port, and `talos.example` without `https://` to apid's 50000 as before.
  poctos 0.3.0 and older sent `https://talos.example` to 50000. The review says under such an endpoint where poctos
  connects, and Home shows that address. A cluster you imported with such an endpoint now connects to 443: if apid
  answers on 50000 there, import the talosconfig again with the endpoint written as `https://talos.example:50000` or
  `talos.example`, and remove the old cluster.
- **A name missing from the node's certificate is said as such.** An endpoint at a DNS name, a load balancer or a
  port forward whose name `machine.certSANs` lacks used to fail as "cannot be reached". Now poctos names the missing
  name, says to add it to `machine.certSANs` without a reboot, and lists the names the certificate has. **Every
  30 s** pauses when every endpoint fails that way.

## Under the hood

- Built against talos-kmp v0.4.0. The guide's security page now says that poctos follows the phone's proxy, as it
  did before without saying so.
