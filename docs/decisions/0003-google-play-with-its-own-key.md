# 0003: Google Play gets a signing key of its own

Status: accepted (25 December 2026). [0006](0006-one-release-for-both-channels.md) changes who builds the bundle and who uploads it.

## Context

The releases are on GitHub, where Obtainium can follow them, signed with poctos's release key. F-Droid was to be the first store. In
December 2026 it judged the project too new, so Google Play is next and F-Droid follows later, without a date.

New apps go to Google Play as an app bundle. Google builds the APKs from it and signs them, so it has to hold the key they are
signed with. The release key could not be that key even if the project wanted it: it is an elliptic curve key (P-384), and Google
takes a developer's own key only as RSA of 2048 bits or more.

## Decision

- Google Play signs with an app signing key that Google generates and keeps (Play App Signing).
- The bundle is signed with an upload key, which is used for uploads to Google Play and for nothing else.
- The release key stays the key of GitHub, Obtainium and later F-Droid and IzzyOnDroid. It is never handed to Google.
- The package name is `io.github.johnnycube.poctos` everywhere, without a suffix. It is one app.
- The bundle is built from the same commit as the APK of the release and has the same version code. It is made by hand on the
  maintainer's computer; no workflow has a key.
- The bundle carries no list of dependencies that only Google can read. The SBOM of the release names them in the open.
- About links the privacy policy, which Google Play asks for in the app.

## Consequences

- An install from Google Play and one from the other sources never update each other, and a phone cannot have both. To change the
  source, poctos has to be uninstalled, which deletes its vault. There is no export yet, so the talosconfigs are imported again.
- Whoever installs from Google Play trusts Google to build and sign what was uploaded. The code, the libraries and the
  assets of such an APK can be compared with the release; the manifest and the resources come out of Google's build and cannot be
  compared byte for byte. This holds only while Google's automatic protection is off; it was on for 1.1.1 and off for
  1.1.2. For the APK on GitHub nothing changes: everybody can build it and compare it whole.
- Once Google Play has its certificate, the project publishes its fingerprint beside the release key's and says which source uses
  which. It may be more than one: Google can change its key and may add a second kind of signature. The certificate of the upload
  key is not published, because no installed app carries it.
- If the upload key is lost or leaks, Google replaces it, and no install is affected. Google keeps the app signing key. For the release key
  nothing changes: without it there is no update for the installs from GitHub.
- People who check the app for Google Play need no cluster and no key: the demo in the app is enough
  ([decision 0004](0004-demo-cluster.md)).
- Google Play shows the developer crashes and similar measurements of phones whose owners share them with Google. poctos sends
  nothing for it, and the privacy policy says how it is.
