<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- **Mounts of the types `nfs` and `tmpfs`, new in Talos 1.15, show their name** in a machine's mounts; before, they
  showed as "8" and "9".

## Talos 1.15

Talos 1.15 is not released yet and not supported yet. poctos's connection to the machines was tried on a computer
against a throwaway cluster of the prerelease v1.15.0-rc.0, and needed no change. The app itself was not tried against it,
neither on an emulator nor on a phone.

A cluster made with Talos 1.15 has larger keys of another kind (ECDSA instead of Ed25519). poctos imports such a
talosconfig as before. Its QR code is denser, so it may need the phone a little closer or farther away. A talosconfig
made with the new option `--with-pqc` is refused at the import: poctos cannot use its key.
