<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## New

- **About.** **About** at the foot of Home takes the place of **Licences**, which is now its last row. It shows the
  version, why poctos exists, the library talos-kmp, who makes poctos, and four links: the website, the source code of
  poctos and of the library, and the author's website.
- **Links to the web, poctos's first.** They are four fixed https addresses, shown on the screen, and open in your
  browser when you tap them. poctos hands over the address and nothing else, makes no request itself and asks for no new
  permission.

- **Keys for a hardware keyboard.** `/` goes to a log's filter, Ctrl+R refreshes, Ctrl+1 to 9 open your clusters in the
  order of Home, and Esc closes or goes back. Android's overview of the shortcuts (Meta and `/`) lists the keys that work on
  the present screen, and the guide has them all. No key reboots or shuts down a machine, removes a cluster, opens the write
  window or unlocks poctos.
- **Mouse and trackpad.** Rows and buttons get a tint under the pointer, links show the hand, and a button that is only an icon
  says its name after a moment, for the pointer and for the keyboard's focus.

## Changed

- **Esc closes an open sheet before it leaves the screen**, and so does Android's back for the sort and the log line. In the import Esc goes
  back one step, as Android's back does.
- **In a log Tab stops once**, not at every line; Up and Down go from line to line, and the line with the focus has a ring.
- **The keyboard's focus stays where you are**: inside an open sheet, back on the control that opened it, on the row you left
  a screen by, and on the screen when the focused control goes away. Before, the keys could stop working until the next tap.
- A licence and the disks, mounts and network of a machine can be scrolled with the keyboard.

- The licence screen says that the source is published with poctos 1.0.

- **Mounts of the types `nfs` and `tmpfs`, new in Talos 1.15, show their name** in a machine's mounts; before, they
  showed as "8" and "9".
- **The QR scanner reads large codes at more distances.** When a picture gives nothing, poctos looks at its middle
  once more, enlarged. In a test with drawn pictures, the larger code of a cluster made with Talos 1.15 was read at 14 of
  20 distances instead of 5, and tilted and with noise at 5 instead of none. So it still needs some patience: the
  scanner's hint now says to fill the picture and to move slowly closer. No phone has tried it yet.

## Fixed

- **Closing the progress view of a reboot or shutdown no longer frees the machine's actions.** Before, a second one could be
  sent while the first had no answer. Now they stay off until the machine is back or off, or for 10 minutes after it took
  the write, and **Show progress** in the Actions opens the view again. This holds on the machine's screen until poctos
  ends, not for the same machine in a cluster you imported twice; a second write always needs its own confirmation.
- **Security: a certificate with a role poctos did not know was called "read-only"** when it had `os:reader` too. Talos
  has had `os:meta:writer` since 1.13, and 1.15 adds `os:content-library:writer`: both may change something on a machine.
  Such a certificate now says **can change machines**, and one with a role poctos does not know **unknown role, may do
  more**. What poctos itself may do with a certificate did not change: reboot and shutdown still need `os:operator` or
  `os:admin`. A cluster that is already imported shows the new words too. Look at yours on Home.
- **The role names of a certificate are cleaned before they are shown**, like every other text from a talosconfig. A
  crafted certificate could turn the direction of the warning that names its roles.
- **Security: a key could stay in the vault without a cluster.** A certificate made by hand, with a line break in a role
  name, crashed the import after its key was stored. Such a certificate is now refused with a reason. When storing a
  cluster fails for any other reason, poctos removes the key again, and after each unlock it removes keys that belong
  to no cluster.
- **Security: a role with a blank before or after its name**, as in ` os:admin`, was called "no role that can read", but
  Talos accepts it. poctos now warns as Talos reads it. It does not reboot or shut down a machine with such a role.
  A cluster you imported before shows the old words until you import it again.
- **Only an organization of a certificate is read as a role.** A common name in the same part of the subject was shown
  as a role too, and counted as one where poctos checks a reboot or shutdown; Talos never did either.
- **Security: a broken certificate could end the app at the import**, one with text that is not valid in its subject for
  example. It is now refused as a certificate that cannot be read, and the same holds for the CA and the key.
- **A long list of roles is cut** with "and 36 more" and never hides a role of Talos. Names that look alike, hold a comma
  or hold blanks you cannot see are told apart.
- **A certificate that can write but not read says so** in the review, before you import it.
- **An import that a lock cut short says what it stored.** After the unlock, poctos names the clusters that are stored and
  those that are not.
- **A lock closes the system's question for a write window** that is still open. Before, the question stayed; its answer
  never opened a window.

## Talos 1.15

Talos 1.15 is not released yet and not supported yet. poctos's connection to the machines was tried on a computer
against a throwaway cluster of the prerelease v1.15.0-rc.0, and needed no change. The app itself was not tried against it,
neither on an emulator nor on a phone.

A cluster made with Talos 1.15 has larger keys of another kind (ECDSA instead of Ed25519). poctos imports such a
talosconfig as before. A cluster that is upgraded keeps its keys until its CA is rotated with `talosctl rotate-ca` of
1.15. A talosconfig made with the new option `--with-pqc` is refused at the import: poctos cannot use its key.

## Known problems

- **The two links to GitHub in About lead to a page that says 404** until the repositories become public with 1.0.
