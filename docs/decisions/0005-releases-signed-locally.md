# 0005: GitHub builds a release, the maintainer signs it on their own computer

Status: accepted (25 December 2026). [0006](0006-one-release-for-both-channels.md) changes the point about the bundle for Google Play.

## Context

Release 0.1.0 was built and signed by a workflow, with the key in the secrets of the repository. The others up to 1.0.2 were built and
signed on the maintainer's computer. Both have a weakness:

- Android installs an update only if the same key signed it. That protects installed apps even when the GitHub account or a workflow is
  taken over, but only while the key is not on GitHub too.
- A local build can differ from the one GitHub makes of the same tag. On 25 December 2026 the APK of 1.0.2 was first published
  with assets that another JDK's zlib had compressed, because the local build took them from the build cache.

## Decision

- `release.yml` builds the unsigned APK and the SBOM from the signed tag, and GitHub attests both. No job signs or reads a secret.
- The files wait in a draft release, not in an artifact of the run. A draft does not expire and has its notes already, and going public
  is one last step on what was checked. Only those who may write to the repository see it, so neither Obtainium nor F-Droid finds the
  unsigned APK. Somebody could publish the draft by hand on the website; no phone would install that APK, and its name says why.
- `tools/sign-release.py` signs that file on the maintainer's computer, after it checked the tag, the checksums and the attestation, and
  makes the release public only after it checked the signed APK. The published APK is the built one plus a signature.
- The maintainer's computer takes no trust from GitHub's `main`. Its own allowed-signers file, outside the repository, must have the key
  that signed the tag and the commit the script comes from. The script checks this itself, but a changed script would not, so the
  commit is checked with git before the script runs.
- An APK of a local Gradle build is not published, also not when GitHub cannot build.

## Consequences

- A release needs the maintainer's computer with the key. The tag alone publishes nothing.
- That a taken-over account cannot make an update that installs over the app rests on three things: the key is not on GitHub, the
  commit is checked before its script runs, and the maintainer builds the tag and compares before publication. The attestation alone does
  not show the last one: it names the workflow, tag and commit, and the runner of the job that attests, not of the one that builds.
- `main` must end in a commit signed by the maintainer when a release is signed, so not in one of GitHub's merge button.
- GitHub's attestation is for the unsigned APK, which has another checksum than the published one. Users check the certificate, and can
  build the tag and compare.
- `verify-release.yml` builds the tag once more after the release and compares.
- F-Droid can still publish the same signature later: it builds the tag and compares with the published APK, which is GitHub's build of that
  tag plus the signature.
- The bundle for Google Play stays outside: the maintainer builds it with `playBundle` and signs it with the upload key. Its code, libraries
  and assets are compared with the published APK before it is uploaded.
- The task `releaseApk` remains for a signed build of one's own. It takes the release key only, whose certificate `ReleaseSigning` names; a
  fork puts its own there.
