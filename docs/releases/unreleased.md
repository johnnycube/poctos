<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- **The member list keeps its sort when poctos starts again.** Each cluster remembers the column and the direction
  you sorted its machines by, in the encrypted database, and forgets them when you remove the cluster. Nothing about
  the machines is stored.

## Fixed

- **poctos locks before it shows anything when the phone slept while you were away.** On Android 14 and newer,
  Android pauses an app a short while after you leave it, and a paused app learns that the screen turned off only
  when you return. If you unlocked the phone and opened poctos again within 60 seconds, it could show the screen you
  left for a fraction of a second before it locked. Now poctos locks before it shows anything if the phone went to
  sleep in the meantime. If the phone stayed awake while the screen was off, because it was off only briefly or
  because another app kept it awake (music playing, for example), the lock still comes that fraction of a second late.
  The guide now says when a lock takes effect while Android has paused poctos.

## Under the hood

- Only the confirmation sheet can make a confirmation, and the compiler now proves it: code outside the design
  system's sheet that tried to make a held or typed confirmation, to skip the hold or the typing, no longer compiles,
  and a build check compiles such attempts in a feature and requires the compiler to refuse each one.
- The architecture checks now refuse a suppressed compiler warning whose name is not written in capitals, which the
  compiler matched anyway without the error the build expected, and platform-specific declarations outside the core,
  such as a type alias that could have stood in for a confirmation, whatever annotations or comments stand around
  them. A build check's forgery that forgets to name its expected error now fails instead of passing as a control.
- The build's write-safety checks no longer fail now and then on a busy machine: they read what the build is made of
  before any task runs, instead of while other tasks change it.
