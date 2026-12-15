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

## Changed

- The licence screen says that the source is published with poctos 1.0.

- **Mounts of the types `nfs` and `tmpfs`, new in Talos 1.15, show their name** in a machine's mounts; before, they
  showed as "8" and "9".
- **The QR scanner reads large codes at more distances.** When a picture gives nothing, poctos looks at its middle
  once more, enlarged. In a test with drawn pictures, the larger code of a cluster made with Talos 1.15 was read at 14 of
  20 distances instead of 5, and tilted and with noise at 5 instead of none. So it still needs some patience: the
  scanner's hint now says to fill the picture and to move slowly closer. No phone has tried it yet.

## Fixed

- **Security: a certificate with a role poctos did not know was called "read-only"** when it had `os:reader` too. Talos
  has had `os:meta:writer` since 1.13, and 1.15 adds `os:content-library:writer`: both may change something on a machine.
  Such a certificate now says **can change machines**, and one with a role poctos does not know **unknown role, may do
  more**. What poctos itself may do with a certificate did not change: reboot and shutdown still need `os:operator` or
  `os:admin`. A cluster that is already imported shows the new words too. Look at yours on Home.
- **The role names of a certificate are cleaned before they are shown**, like every other text from a talosconfig. A
  crafted certificate could turn the direction of the warning that names its roles.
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
