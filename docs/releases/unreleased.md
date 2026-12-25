<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Releases

- GitHub builds the APK of a release from its signed tag, and the maintainer signs that very file on their own computer with
  `tools/sign-release.py`. 1.0.2 was built there too. The signing key and its certificate are the same as before, so
  the APK installs over 1.0.2 (`docs/RELEASING.md`, "Sign and publish").
- GitHub states, signed, that its workflow made the unsigned APK and the list of what the app is built from (SBOM) from the tag. `SECURITY.md`
  says how to ask for it.
