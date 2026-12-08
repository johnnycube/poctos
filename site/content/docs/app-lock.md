---
title: Lock and vault
weight: 7
---

poctos keeps every client key in a vault and locks itself whenever you might not be the one holding the phone. The
lock and the vault are the same as pock8s's.

## The vault

- The client certificate and its private key live only in the vault: never in the database, never in logs, never in
  the app's saved state.
- The vault is encrypted with AES-256-GCM. Its key sits in the Android Keystore, in StrongBox when the phone has it,
  and can only be used after you authenticate with strong biometrics or the device credential (PIN, pattern or
  password), for every unlock.
- Talos issues Ed25519 client keys, and the Android Keystore cannot hold or use them for this connection on the
  Android versions poctos supports. So the private key is stored as text inside its vault entry, sealed with the
  vault's key, and decrypted only when a connection is built. The reasons are in
  [decision 0001](https://github.com/johnnycube/poctos/blob/main/docs/decisions/0001-talos-client-key-storage.md).
- The local database holds cluster metadata only (name, endpoints, nodes, CA, roles, certificate expiry, key type).
  It is encrypted with SQLCipher.
- Release builds refuse a Keystore that lives in software only.
- Android backup and device transfer are off for all app data.

## When the app locks

poctos starts locked and asks for your fingerprint, for face unlock where the phone rates it as strong (Android's
class 3), or for the device credential. The lock screen shows nothing about
your clusters. The app locks again:

- after 60 seconds in the background,
- at once when the screen turns off,
- at once when the device locks.

## What a lock does

Locking first cancels every request that is running: what it would have answered is never shown, and neither is a
failure, so nothing flashes when you come back. Then it closes the client of every cluster, which lets go of the
decrypted client keys, and wipes the vault's key material from memory. Android frees the memory of those keys later,
without overwriting it. No request starts until you unlock, and the connections that are idle are closed at once. In
0.1.0 a request that was running at that moment still finished, within 10 seconds, and its connection could then stay
open until it timed out, five minutes at most. An import in progress forgets the talosconfig. After you unlock, the
screens you had open come back and load again by themselves, and **Every 30 s** goes on where it was on.

## When the screen lock is removed

Android invalidates the vault key when you remove the screen lock, that is, set it to None or Swipe. In rare cases
Android can also lose the key for other reasons. poctos then says that the stored credentials can no longer be
decrypted and offers **Reset vault**. Resetting removes your clusters together with their keys, because they cannot
connect without them. Import your talosconfigs again afterwards.

Changing your PIN, pattern or password keeps the vault key, and so does adding or removing a fingerprint or face. The
key accepts the device credential, so Android ties it to your screen lock and not to the enrolled biometrics. poctos
does not notice a newly added fingerprint: whoever can add one knows your device credential, which unlocks poctos
anyway.

## Overlays

If another app draws over poctos, the unlock button does not react and poctos says "Another app is drawing over
poctos. Close it to unlock."

## Screenshots

Every window sets `FLAG_SECURE`: screenshots, screen recording and the preview in the recent apps are blocked.
