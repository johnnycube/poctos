<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Added

- **Import a talosconfig from a QR code.** The import's first step has a third source, "Scan a QR code", beside the
  file and the clipboard. It reads one QR code that holds the talosconfig as plain text, up to 2,953 bytes, enough
  for one context with an `os:reader` key; a larger talosconfig stays a file. The scanned text goes through the same
  contexts, role warning and review as a file. The camera is asked for when you tap "Scan a QR code" and at no other
  time; the code is decoded on the phone, no picture is stored, and the scanner opens only while the import waits
  for it and poctos is unlocked; it ends when you leave the app, when the screen goes off and at once when poctos
  locks. A phone without a camera is told so before anything is asked. Put only an `os:reader` talosconfig in a QR
  code, and close the code where it is shown, on the other screen or the printout, as soon as poctos says "Scanned".
  Not tried yet with a real camera: the scan was tested with generated codes on a computer only.

- **Open the same cluster in pock8s.** The member list shows the address of the cluster's Kubernetes API and a
  button for pock8s. pock8s 0.4, released together with this version, can take the address from another app: with it
  the button says **Open in pock8s** and hands pock8s the address and nothing else, only when you tap, and only to a
  pock8s that its developer signed. With an older pock8s the button says **Open pock8s**, opens it, and you choose
  the cluster there. Not tried on a phone yet, and neither is the check of who signed pock8s, which only Android on
  a device can make.

## Changed

- **A file you pick while poctos locks behind the picker is read after the unlock**, once, instead of being dropped.
  While it is read the import shows "Reading the talosconfig". A lock during the read stops it and drops what it had
  read, and the screen says so after the unlock; a file that has not arrived after 30 seconds (an app that fetches
  it from the network, say) is given up with its own sentence. A second tap on **Open file** or **Scan a QR code**
  while one is open does nothing. Not tried yet with a real document provider, such as a cloud storage app or a slow
  one: tested on a computer only.
- **The import's review shows every endpoint and node whole**, also at twice the font size on a small phone with the
  longest address a talosconfig can name.
- **Home shows every endpoint's port.** Home cut the joined endpoints in the middle, so the `:443` of an endpoint
  that was not the last could vanish. Now an endpoint that does not fit moves to the next line whole, and only an
  endpoint too long for a line of its own is shortened, in its middle, so its port stays visible.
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
- **Two registrations with an endpoint on the same host count as one server.** A reboot or a shutdown asks for the
  strictest confirmation of every registration of the same server. poctos compared whole addresses, so
  `https://host` (port 443) and `host` (port 50000) counted as two servers when their CAs differed; now it compares
  the host alone. Today every cluster asks the same, so nothing changes for you yet.
- **A name missing from the node's certificate is said as such.** An endpoint at a DNS name, a load balancer or a
  port forward whose name `machine.certSANs` lacks used to fail as "cannot be reached". Now poctos names the missing
  name, says to add it to `machine.certSANs` without a reboot, and lists the names the certificate has. **Every 30
  s** pauses when every endpoint fails that way.
- **The guide says that poctos follows the phone's proxy**, as it did before without saying so, and what the proxy
  learns: which endpoint you connect to and when. Not tried on Android: the proxy was tested on a computer only.

## Fixed

- **Security: a copied log line could stay on the clipboard after you came back to poctos.** If its 60 seconds ran
  out, or poctos locked, while you were in another app, poctos was to clear it when you came back; that clear did not
  always run. pock8s, which shares this code, showed it on an emulator: a copied value was still there 102 seconds
  after the copy, and after a lock and an unlock. poctos 0.2.0 and 0.3.0 have this for copied log lines and for text
  you select and copy yourself.
- Now poctos clears such a copy the moment its window is in front again, before anything else, also while poctos is
  still locked. The 60 seconds count while Android holds poctos frozen in the background and while the phone sleeps.
- What cannot be promised: Android lets poctos look at the clipboard only while poctos is in front, and poctos clears
  only its own copy, so a clear that falls due while you are away happens when you come back. Until then the copy
  stays. A keyboard that keeps its own clipboard history is outside poctos's reach. The note after a copy in a log now
  says when the copy is cleared, and the guide and the security page say what cannot be promised.
- Only poctos's own copy is cleared: what you copied since, in poctos or in another app, stays.
- **Screen off.** A copy, then the power key while poctos is in front: the copy stayed until poctos was in front again,
  past the lock and the 60 seconds, since Android does not let poctos look at the clipboard once the screen is off; a
  test on an emulator showed it. Now poctos clears it as the screen goes off, without looking: until that moment
  Android told it of every change of the clipboard. If poctos was not in front when the screen went off, or a screen
  saver was over it, the copy still waits for your return.
- Checked on an emulator: a copy left for another app is cleared within 2 seconds of the return, another app's copy
  stays. Not yet tried on an emulator or a device: the clear at screen-off.

## Under the hood

- The QR import adds CameraX 1.7.0 and ZXing 3.5.4, the `CAMERA` permission (asked only for a scan; the camera is
  not required, so the app installs on a phone without one) and a scanner activity that no other app can start.
  CameraX brings two small native libraries, `libimage_processing_util_jni.so` and `libsurface_util_jni.so`, for
  each of the four ABIs, and a disabled, non-exported service, `androidx.camera.core.impl.MetadataHolderService`,
  that only holds its default configuration. The launcher stays the only exported activity.
- poctos can now see one other app, pock8s (`<queries>` in the manifest), to check who signed it. This needs no
  permission, and no other app is visible to it.
- The QR scanner and the file picker keep pock8s's rules: the scanner's copy of each camera frame and the decoder's
  own copies of a code are overwritten after every decode, and a picked file's bytes and characters as soon as they
  are decoded. An app that fails while it hands over a file gives "cannot be read" instead of ending poctos, and
  when it fails only in closing the file afterwards, what poctos read is overwritten too. poctos reads at most two
  files at a time. An app that never answers holds one of those two places after the 30 seconds, until it answers
  or poctos ends; when both are held, **Open file** says that two earlier files have not arrived and asks you to
  paste the talosconfig, or to close poctos completely, by swiping it away from the recent apps, and open it again.
- Android's regex engine refuses some patterns the computer's accepts, such as a bare `}`; pock8s crashed on an
  emulator because of one. A new test now reads every regex in poctos's code and refuses those shapes. It found none in
  the app; the test also refuses a bare `]` to be safe, and the one it found, in a build check that runs only on the
  computer, is escaped. A second test compiles the same patterns on a device and loads the parts of poctos that hold
  them. Not yet tried on a device: that second test.
- Built against talos-kmp v0.4.0.
