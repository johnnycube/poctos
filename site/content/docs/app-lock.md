---
title: Lock and vault
description: How poctos stores the Talos client key in an encrypted vault, when the app locks, what a lock stops, and what happens to the clipboard.
weight: 8
---

poctos keeps every client key in a vault and locks itself whenever you might not be the one holding the phone. The
lock and the vault are the same as pock8s's.

## The vault

- The client certificate and its private key live only in the vault: never in the database, never in logs, never in
  the app's saved state.
- The vault is encrypted with AES-256-GCM. Its key sits in the Android Keystore, in StrongBox when the phone has it,
  and can only be used after you authenticate with strong biometrics or the device credential (PIN, pattern or
  password), for every unlock.
- Talos up to 1.14 issues Ed25519 client keys, and the Android Keystore cannot hold or use them for this connection on
  the Android versions poctos supports. Clusters made with Talos 1.15, or whose CA was rotated with it, get ECDSA
  keys; poctos stores every key the same
  way. So the private key is stored as text inside its vault entry, sealed with the
  vault's key, and decrypted only when a connection is built. The reason: the Keystore offers Ed25519 only from
  Android 13 and where the phone supports it, and the Talos client library cannot sign the connection with a
  Keystore-held Ed25519 key. This is revisited when poctos needs Android 13 and the library can. A read-only key on the
  phone limits what a leaked key can do; see [Read-only and admin registrations](../registrations/).
- The local database holds cluster metadata only (name, endpoints, nodes, CA, roles, certificate expiry, key type).
  It is encrypted with SQLCipher.
- Release builds refuse a Keystore that lives in software only.
- Android backup and device transfer are off for all app data.

## When the app locks

poctos starts locked and asks for your fingerprint, for face unlock where the phone rates it as strong (Android's
class 3), or for the device credential. The lock screen shows nothing about
your clusters. The app locks again:

- after 60 seconds in the background, counted also while the phone sleeps,
- when the screen turns off,
- when the device locks.

The lock screen asks for your fingerprint or credential by itself once per lock, as soon as poctos's window has the
focus: on a phone when poctos is in front, in split screen or a freeform window once you tap it. It does not ask
while the screen is off or the phone's own lock screen shows, and a lock closes a prompt that is still open; the
prompt comes when you are back. If you cancel the prompt, tap **Unlock** to ask again.

## When Android pauses poctos

On Android 14 and newer, Android pauses (freezes) an app a short while after you leave it. On the Android 17
emulator that took about 10 seconds after switching to another app, and a little over a minute after going to the
home screen. A paused app runs nothing, so poctos cannot lock while it is paused. The lock for a screen that turned off,
and the lock after 60 seconds, take effect when you return to poctos:

- If 60 seconds have passed, poctos locks before it shows anything.
- If the phone went to sleep while you were away, poctos locks before it shows anything, also within the 60 seconds.
- If the phone stayed awake while the screen was off, because it was off only briefly or because another app kept the
  phone awake (music playing, for example), poctos locks a fraction of a second after you return, and the screen you
  left may show for that moment.

Until poctos locks, the vault's key and the decrypted client keys stay in the paused app's memory. Reading them there
takes full (root) access to the phone or a debugger, and release builds of poctos do not accept a debugger.

## What a lock does

Locking first closes every [write window](../writes/#the-write-window), so a write you confirmed but that has not
left yet is not sent; a write already on its way goes on, and poctos records its outcome. A write whose secure
connection to the machine is still being set up when the app locks is not sent either, and poctos says so. If the
machine has not even answered the connection yet, poctos may not learn that in time: it then shows the outcome as
unknown, the careful answer, though nothing was sent. Going to the background
closes the write windows as well, at once, even though the app itself locks only after 60 seconds. Then locking
cancels every request that is running: what it would have answered is never shown, and neither is a
failure, so nothing flashes when you come back. Then it closes the client of every cluster, which lets go of the
decrypted client keys, and wipes the vault's key material from memory. Android frees the memory of those keys later,
without overwriting it. No request starts until you unlock, and the connections that are idle are closed at once. In
0.1.0 a request that was running at that moment still finished, within 10 seconds, and its connection could then stay
open until it timed out, five minutes at most. An import in progress forgets the talosconfig. After you unlock, the
screens you had open come back and load again by themselves, and **Every 30 s** goes on where it was on.

## The clipboard

poctos copies in two ways: **Copy** and **Copy line** in a [log](../logs/#copy), and text you select and copy
yourself, such as the `talosctl` command and the CA fingerprint when you [add a cluster](../add-cluster/), part of a
log line in its sheet, or the text in a log's filter field. All of it is copied as sensitive: on Android 13 and newer the clipboard preview hides it, and
keyboards that honour the flag keep it out of their clipboard history. poctos takes the copy off the clipboard after
60 seconds and when it locks, but only while the clipboard still holds it: what you copied since, in poctos or in
another app, stays. Android lets poctos look at the clipboard only while poctos is in front, and poctos clears only its
own copy. If you turn the screen off while poctos's window has the focus, with no screen saver over it, it clears the
copy right then without looking: until that moment Android told it of every change of the clipboard. Otherwise, as
when another app, the notification shade or the system's unlock prompt was in front, or the screen went off while you
were elsewhere, poctos clears the copy the moment you are back in it, before anything else, also while poctos is still
locked: the unlock prompt comes only after that, and when the prompt closes, poctos tries once more. So in split
screen or a freeform window, a locked poctos shows its unlock prompt only once you tap its window. Until then the copy
stays on the clipboard; on Android 13 and newer it stays hidden from previews. poctos cannot promise more than that: if
another window takes the front before poctos could look, for example the notification shade pulled down the moment you
return, and you leave poctos again without coming back to it, the copy stays until you next open poctos. A keyboard that
keeps its own clipboard history is outside its reach. If Android ends poctos in the meantime, or you swipe it away, the
next start clears the copy, or lets the rest of its 60 seconds run out. The notice a log shows after a copy goes once
the copy is off the clipboard, cleared or replaced, and when poctos locks.

A log line can carry terminal control codes, such as the escape sequences that colour or hide text. poctos leaves
them out of every copy: tabs and line breaks stay, a Windows line end becomes a line break, and a carriage return on
its own becomes a space, so the words on either side stay apart. So when you paste into a terminal, a hidden sequence
or a carriage return cannot act there.

When you select text, the menu offers **Copy** and **Select all**, in a text field also **Cut** and **Paste**. It does
not offer Translate or other apps that process text, nor the actions Android suggests for a selection, such as opening
an address: they would hand the text to another app without the sensitive flag. For the same reason Android's smart
selection is off, so a long press does not send the text to the system's text classifier; it selects the word under
your finger.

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
