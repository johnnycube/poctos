<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- **The keyboard is asked not to learn the hostname you type for a shutdown**, as pock8s asks for its typed
  confirmations. The log's filter asks the same and turns autocorrect off: a filter can name a host or a secret. It is a
  request, and a keyboard decides what it does with it: on an emulator Gboard went into its incognito mode in the log's
  filter and still showed its strip of suggestions. The hostname's field and other keyboards were not tried.

## Fixed

- **Security:** after more than 60 seconds in another app, a sensitive copy, such as a log line, could stay on the
  clipboard under the unlock prompt and be cleared only after the unlock; leaving the prompt with Home then left it
  there. pock8s showed this in 1 of 3 runs on an emulator, and poctos's lock asked for its prompt the same way: as
  poctos came back, before it could look at the clipboard, so the prompt could take the front first. Now the prompt
  comes only once poctos has looked and cleared its copy, and when the prompt closes, for any reason, poctos tries a
  clear it could not do once more. It still never clears what it has not seen to be its own copy. So in split screen
  or a freeform window, a locked poctos shows its unlock prompt only once you tap its window. As in pock8s, the lock
  screen does not ask while the screen is off or the phone's lock screen shows, and a lock closes a prompt that is
  still open; before, a lock as the screen went off could use up its prompt unseen, and you came back to a failure
  and no prompt. Not yet tried on an emulator or a device.
- The "Copied" notice above a log, after **Copy** or **Copy line**, stayed for its 10 seconds after the clipboard was
  cleared, and came back with the log after an unlock when a lock had cleared it. It now goes once the copy is off the
  clipboard, cleared or replaced, and when poctos locks. Not yet tried on an emulator or a device.
- A copy that Android refuses as too large for its clipboard no longer ends poctos: the log says that the lines could not
  be copied, and the clipboard is as it was. No such crash is known: the log copies at most 200,000 characters, well
  below the limit. pock8s has the same guard.
- **The QR scanner lets go of the camera at once** when it closes: when poctos locks, when the screen goes off and when
  you leave the app. It used to release the camera only when Android stopped the scanner, which can come seconds
  later while the screen is off. In one sample on an emulator, not repeated, Android still listed poctos as using the
  camera about 4 seconds after the power key; an earlier walk saw no camera client 5 seconds after the screen went off.
  Not yet tried on an emulator or a device.
