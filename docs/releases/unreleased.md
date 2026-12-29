<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Fixed

- **Open in pock8s** accepts a pock8s from Google Play on Android 16 and older too. Google signs pock8s with one key for these versions and with
  two others for Android 17 and newer, and poctos 1.1.1 knows only the two. On Android 16 and older it says of a pock8s from Google Play that
  it is not signed by its developer, and sends it nothing. poctos still refuses any other app that uses the name.
- On a tablet nothing lies under the taskbar or the three buttons any more. Before, they covered what stood last on a screen: the last
  machine of the list, **Reboot** and **Shut down**, the last etcd members, the newest lines of a log and its button to follow again.
  With large text they also covered the answers in the sheet of a reboot or a shutdown. The same holds for a phone held sideways where
  it shows the rail. With gestures, a narrow strip at the lower edge stays empty for the handle.
- While you type in the filter of a log, the log ends above the on-screen keyboard, on a phone and on a tablet. Before, its last lines lay
  under it, however far you scrolled, and so did the button to follow again. A log that follows shows its newest line there,
  and also after the keyboard has closed. On a tablet the machine beside its log ends above the keyboard too, so **Reboot** and
  **Shut down** can be scrolled into reach while you type.
- On a tablet with gesture navigation, a slow swipe up brings a taskbar that floats over the app and covered what stood last on a screen.
  In a large window the machines, a machine with its disks, mounts and network, the logs, Home, the import, the settings, About and the
  licences have room at their end now, so the last entry scrolls clear of the bar. The newest line of a log that follows rests that much
  higher.

## New beside the app

- The [installation guide](https://poctos.johanneskueber.com/docs/install/#verify-an-install-from-google-play) names all three certificates that
  a poctos from Google Play can show, and says which versions of Android see which. It lacked the one that Android 16 and older see.
- `scripts/release.sh publish` has the option `--production`: the bundle goes to Google Play's production track as a full release, after one
  question, and not as a draft on a testing track (`docs/RELEASING.md`, "Straight to production").
