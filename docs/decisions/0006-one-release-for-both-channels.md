# 0006: One release goes to GitHub and Google Play together

Status: accepted (26 December 2026). It changes two points of [0003](0003-google-play-with-its-own-key.md) and
[0005](0005-releases-signed-locally.md): who builds the bundle, and that nothing uploads it.

## Context

The APK on GitHub was GitHub's build plus a signature, and the bundle for Google Play a second build on the maintainer's computer. The two
had to be compared by hand, and the uploads were two procedures that could drift apart. Both keys lay on that computer all the time.

## Decision

- One tag, one build of GitHub's, one script. `release.yml` builds the unsigned bundle beside the unsigned APK, runs the checks that
  `playBundle` runs before it signs, attests both, and puts both into the draft release. `scripts/release.sh` takes both from there.
- Neither channel gets anything before both files are signed and checked. Google Play comes first and GitHub last, because Google can refuse
  an upload and a public release cannot be taken back.
- The signed bundle is not put on GitHub. The unsigned one leaves the draft when the release becomes public. After that the artifact of the
  workflow run still has it, for 30 days.
- The keys come from the maintainer's OpenBao when they are needed, one at a time, into a folder in memory that goes when the step ends.
  Publishing needs neither: the tools check what is signed already without a key.
- The upload may be automatic. A service account of Google's sends the bundle and the listing with fastlane, as a draft, to a testing track
  unless the maintainer names production and confirms it. With `--production` it goes there as a full release
  instead, after a question. Without a service account the script names the file and waits for the upload by hand.
- fastlane is pinned with every gem by checksum (`scripts/fastlane`), and runs only once both signing keys are gone.
- No workflow gets a key or the service account. That stays as it was.

## Consequences

- What Google gets is what GitHub built and attested, so the comparison of two builds before the upload falls away. Before it signs,
  `tools/sign-bundle.py` holds the code of the bundle against the APK of the same draft, so the maintainer's own build of the tag, compared
  with that APK, speaks for it too. Comparing Google's APKs with the published one stays.
- The service account is a new thing that can leak. It can upload, but not sign: Google takes only a bundle with the upload key. What it
  can do beyond that is in `SECURITY.md`.
- fastlane brings about a hundred gems of other authors to the maintainer's computer. They run as the maintainer, as every program there does.
  Whoever does not want that uploads by hand, with `--by-hand`.
- The listing goes with the upload. Google may show a changed listing before the release that it belongs to.
- The first bundle of the app is uploaded by hand, as the API knows no app without one.
- A bundle can still be tried before the tag (`--head`). It is built on the maintainer's computer and is no release: if Google gets it, its
  version code is used up.
- Loading keys from a server makes a release depend on it. `--local` signs with keystores from a medium when it cannot be reached.
- The login to OpenBao becomes what has to be guarded: its token lies in a file and can fetch the keys until it expires or is revoked.
