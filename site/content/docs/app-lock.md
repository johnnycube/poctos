---
title: Lock and vault
description: How poctos stores the Talos client key in an encrypted vault, when the app locks, what a lock stops, and what happens to the clipboard.
weight: 12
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
- The local database holds no key of a cluster. It holds what describes it (name, endpoints, nodes, CA, roles, certificate
  expiry, key type), how you sorted its lists, and the log of the reboots and shutdowns you sent.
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

When poctos locks:

1. Every [write window](../writes/#the-write-window) closes. A write you confirmed but that has not left yet is not sent. A
   write already on its way goes on, and poctos records its outcome. If the machine had not even answered the connection
   yet, poctos may show the outcome as unknown, though nothing was sent.
2. Every request that is running is cancelled. Its answer is never shown, and neither is a failure.
3. The connections to every cluster close, and poctos lets go of the decrypted client keys. Android frees their memory later,
   without overwriting it.
4. The vault's key material is wiped from memory.
5. An import in progress forgets the talosconfig.

No request starts until you unlock. Then the screens you had open come back and load again by themselves, and
**Every 30 s** goes on where it was on.

Going to the background closes the write windows at once, though the app itself locks only after 60 seconds.

## The clipboard

You can copy a log with **Copy** and one line with **Copy line** ([Logs](../logs/#copy)). You can also select and copy text,
such as the `talosctl` command or the CA fingerprint when you [add a cluster](../add-cluster/).

poctos marks every copy as sensitive. On Android 13 and newer the clipboard preview then hides it, and keyboards that
honour the mark keep it out of their history. A keyboard that keeps its own history anyway is outside poctos's reach.

poctos takes its copy off the clipboard after 60 seconds and when it locks. What you copied since, in poctos or in another
app, stays. Android lets poctos look at the clipboard only while poctos is in front, so there are limits:

- If poctos was not in front at that moment, it clears the copy as soon as you are back in it, also while it is still
  locked. In split screen, tap poctos's window first.
- If you leave poctos again before it could look, for example because you pulled down the notification shade, the copy stays
  until you next open poctos.
- If Android ended poctos, or you swiped it away, the next start clears the copy or lets the rest of its 60 seconds run out.

The notice a log shows after a copy goes once the copy is off the clipboard, and when poctos locks.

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
decrypted and offers **Reset vault** below **Unlock**. See [Reset vault](#reset-vault).

Changing your PIN, pattern or password keeps the vault key, and so does adding or removing a fingerprint or face. The
key accepts the device credential, so Android ties it to your screen lock and not to the enrolled biometrics. poctos
does not notice a newly added fingerprint: whoever can add one knows your device credential, which unlocks poctos
anyway.

## When the vault or the cluster list does not open

poctos deletes nothing because of an error. The lock screen says what happened, and **Unlock** is the first
button, because many errors pass. Only a device that poctos cannot run on gets no button.

- **The phone gave no answer.** The Android Keystore or the phone's storage failed for a moment. Try again. If it stays so,
  free some storage space or restart the phone. If the cluster list never opens and there is no **Start over**, clear
  poctos's storage in Android's settings and import your talosconfigs again.
- **You had too many tries, or Android closed its prompt.** Nothing is wrong with the vault, so only **Unlock** is there. After too
  many tries wait a minute, or lock the phone and unlock it with your PIN, pattern or password.
- **The device keeps keys in software only.** poctos needs secure hardware for its keys and cannot run on such a device. The screen
  says so and has no button: neither another try nor a reset would change that.
- **The vault is damaged**, or its key is gone. Trying again will most likely not help, and **Reset vault** stands below
  **Unlock**.

The cluster list is in a database of its own, which opens after the unlock. If it does not open, poctos says so and offers
**Try again**. When another try will most likely not help, because the database is damaged, its key does not work or this
version of poctos could not convert it, there is also **Start over**, which asks first. Look for an update of poctos before
you start over: the database is still there, and a newer version may open it.

If Android loses the key of that database, nobody can read the list any more. poctos then starts with an empty list and says so
on Home until you tap **OK**. Import your talosconfigs again.

### Reset vault

**Reset vault** and **Start over** do the same. They remove from the phone all your clusters with their keys, and the log of
the reboots and shutdowns you sent. Nothing changes on the clusters themselves. Import your talosconfigs again afterwards.
**Reset vault** does not ask again. Afterwards poctos no longer knows of a reboot or shutdown that is still under way, so
check the machine before you send another. **Reset vault** reacts only once it has stood still for a moment, so a second
quick tap on **Unlock** cannot press it.

## Overlays

If another app draws over poctos, the unlock button does not react and poctos says "Another app is drawing over
poctos. Close it to unlock."

## Screenshots

Every window sets `FLAG_SECURE`: screenshots, screen recording and the preview in the recent apps are blocked.
