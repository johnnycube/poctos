<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Fixed

- **Open in pock8s** accepts a pock8s from Google Play on Android 16 and older too. Google signs pock8s with one key for these versions and with
  two others for Android 17 and newer, and poctos 1.1.1 knows only the two. On Android 16 and older it says of a pock8s from Google Play that
  it is not signed by its developer, and sends it nothing. poctos still refuses any other app that uses the name.

## New beside the app

- The [installation guide](https://poctos.johanneskueber.com/docs/install/#verify-an-install-from-google-play) names all three certificates that
  a poctos from Google Play can show, and says which versions of Android see which. It lacked the one that Android 16 and older see.
- `scripts/release.sh publish` has the option `--production`: the bundle goes to Google Play's production track as a full release, after one
  question, and not as a draft on a testing track (`docs/RELEASING.md`, "Straight to production").
