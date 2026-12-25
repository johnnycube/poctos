<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Settings

- **Rows and keys**, in the new **Settings** at the foot of Home, makes every line of a log at least 48 dp high with **Large**.
  **Compact** is the default and leaves the log as it was, with more lines on the screen. The choice applies at once and is
  kept on the phone, as in pock8s.

## Changed

- On a device that keeps keys in software only, poctos says that it cannot run there and shows no button. **Unlock** and **Try again**
  stood there and could not help.
- The demo says of a shutdown only that the machine starts again by itself after three minutes. It also said that the machine stays off
  until someone powers it on, which is true of a real one.

## Fixed

**With a screen reader**

- "Demo: made-up machines. Nothing is sent." is read before the title of a screen of the demo cluster. It came after everything else.
- Each machine in the list on a phone is read once. Its name, role and address were said a second time after the sentence. The same
  goes for **Every 30 s**, for **Follow**, **Wrap** and **Copy** of a log, and for **Remove** on Home.

**For everyone**

- Removing a cluster closes its write window. If you removed the demo cluster and added it again within the 10 minutes, the window was
  still open.
- The focus ring around the last button of the lock screen is drawn whole. Its lower edge was cut off.

## Releases

- GitHub builds the APK of a release from its signed tag, and the maintainer signs that very file on their own computer with
  `tools/sign-release.py`. 1.0.2 was built there too. The signing key and its certificate are the same as before, so
  the APK installs over 1.0.2 (`docs/RELEASING.md`, "Sign and publish").
- GitHub states, signed, that its workflow made the unsigned APK and the list of what the app is built from (SBOM) from the tag. `SECURITY.md`
  says how to ask for it.
