<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Added

- **Import a talosconfig from a QR code.** The import's first step has a third source, "Scan a QR code", beside the
  file and the clipboard. It reads one QR code that holds the talosconfig as plain text, up to 2,953 bytes, enough
  for one read-only context; a larger talosconfig stays a file. The scanned text goes through the same contexts, role
  warning and review as a file. The camera is asked for when you tap "Scan a QR code" and at no other time; the code
  is decoded on the phone, no picture is stored, and the scanner ends when you leave the app or the screen goes off.
  Put only a read-only key in a QR code, and close it as soon as poctos says "Scanned".

- **Open the same cluster in pock8s.** The member list shows the address of the cluster's Kubernetes API, and **Open in
  pock8s** hands it to pock8s: the address and nothing else, only when you tap, and only to a pock8s that its developer
  signed. It needs a pock8s that can take an address from another app, which no released version does yet (pock8s 0.4
  will); an older one is opened and you choose the cluster there.

## Changed

- **A file you pick while poctos locks behind the picker is read after the unlock**, once, instead of being dropped.
  While it is read the import shows "Reading the talosconfig". A lock during the read stops it and drops what it had
  read, and the screen says so after the unlock; a file that has not arrived after 30 seconds (an app that fetches it
  from the network, say) is given up with its own sentence. A second tap on **Open file** or **Scan a QR code** while
  one is open does nothing.
- **The import's review shows every endpoint and node whole**, at any font size, the longest address a talosconfig
  can name included.
- **The QR scanner** says that the phone has no camera before asking for one, opens only while the import waits for
  it and poctos is unlocked, and ends at once when poctos locks.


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

- The QR import adds CameraX 1.7.0 and ZXing 3.5.4, the `CAMERA` permission (asked only for a scan; the camera is not
  required, so the app installs on a phone without one) and a scanner activity that no other app can start. CameraX
  brings two small native libraries, `libimage_processing_util_jni.so` and `libsurface_util_jni.so`, for each of the
  four ABIs, and a disabled, non-exported service, `androidx.camera.core.impl.MetadataHolderService`, that only holds
  its default configuration. The launcher stays the only exported activity.
- poctos can now see one other app, pock8s (`<queries>` in the manifest), to check who signed it. No new permission,
  and no other app is visible to it.
- The QR scanner and the file picker follow pock8s's rules for both (its step S5b): ZXing's own byte copies of a code
  are zeroed after decoding, as the frame already was; a picked file's bytes and characters are zeroed as soon as
  they are decoded. An app that throws while it hands over a file gives "cannot be read", not a crash, and when it
  fails only in closing the file after handing it over, what poctos read is zeroed too. One that never
  answers is given up after 30 seconds, but keeps one of poctos's two reads until it answers or poctos ends; with
  both kept, **Open file** says that two earlier files have not arrived and asks you to paste the talosconfig, or to
  close poctos completely, by swiping it away from the recent apps, and open it again. Tested with Robolectric and recording
  streams only: no camera and no real document provider (cloud storage, a slow or hanging one) has been tried yet;
  that is part of the phone check before the release.
- Built against talos-kmp v0.4.0. The guide's security page now says that poctos follows the phone's proxy, as it
  did before without saying so.
