# Roadmap

How poctos grew from the read-only browser of 0.1 into version 1.0, what came since, and what may come later. The versions are a sequence,
not dates. `docs/spec.md` describes what is built and why.

Every minor version is a signed tag and release notes in `docs/releases/`; from 1.0 on also the website with the guide for
that version, which stays there beside the guides of later ones. `docs/RELEASING.md` has the steps for the tag and the
release.

## Versions

| Version | Theme | What ships | State |
| --- | --- | --- | --- |
| 0.1 | Read-only browser | Talosconfig import with role advice, vault and app lock, members, the machine screen with services and etcd, refresh, the tablet layouts | Released |
| 0.2 | Proven on a phone | The release build checked on a real device with a hardware-backed Keystore. Narrower Bouncy Castle keep rules, so a smaller APK. Obtainium set up and tried | In part: the signed 0.6.0 was installed through Obtainium and ran on one phone, with Android 17; 0.8.1 ran on a real tablet, by the maintainer. What was not tried is listed below |
| 0.3 | Logs | Logs and dmesg of a machine and of a service: follow, pause, filter, a bounded buffer | Released in 0.2.0 |
| 0.4 | More to read | Disks, mounts and network of a machine as `talosctl get` shows them. Cluster health, certificate warnings and the version skew on the member list. "Every 30 s" keeps asking through connection failures | Released in 0.2.0 |
| 0.5 | Bridges | Open the same cluster in pock8s. QR import of a talosconfig. An Omni context is refused with its reason, endpoints behind a proxy that passes TCP through work, and a name missing from the node's certificate is said as such | Released in 0.5.0 |
| 0.6 | Writes behind a window | Reboot and shutdown of a machine, and nothing else, see "Writes" | Released in 0.2.0 |
| 1.0 | Release | The accessibility, large font, tablet, hardware keyboard and trackpad pass, on emulators; 0.8.1 on a real tablet, by the maintainer. The cold start measured on a flagship phone. The reproducible build, compared on one machine. An import that a lock cut short says what it stored. One write at a time for a machine. The About page. The complete guide, on a website that starts at 1.0. The repository ready to be public | Released in 1.0.0, in part in 0.6.0 |
| 1.1 | Demo cluster | Six made-up machines inside the app, with no certificate and no network (`docs/decisions/0004-demo-cluster.md`). The privacy policy linked in About. The first setting, Rows and keys, for higher lines in a log. What a walk with TalkBack on an emulator found | Released in 1.1.0 |

Releases are numbered for what they add, not by these rows. 0.2.0 shipped several rows early, 0.3.0 the empty states and the
kept sort of the member list, and there was no 0.4.0. `docs/releases/` says what each release holds.

**Not tried before 1.0.0.** The checks below were meant for 1.0 and are moved after it; none of them is done:

- The cold start on a mid-range phone of 2024, which should stay under 1.5 seconds. On a current flagship with Android 17 the first
  frame of 0.6.0 came after 501 ms at the median.
- TalkBack on a real phone, and a second walk with it after the repairs the first one led to. The first was on emulators.
- On a phone: the whole checklist of `docs/RELEASING.md`, "Check a release on a phone", a hardware keyboard, **Open in pock8s** with
  release builds of both apps, and a reboot or a shutdown sent from the app to a real machine.
- An update through Obtainium.

**Also open:**

- The end-to-end test of the vault on a device, with a fingerprint enrolled, and the question whether poctos should say when a
  new fingerprint was enrolled.
- etcd's `NOSPACE` and `CORRUPT` alarms shown as a failure, once their text was seen on a throwaway cluster. No version named.

Which Talos versions the app can talk to follows the library: see
[its compatibility table](https://github.com/johnnycube/talos-kmp/blob/main/docs/COMPATIBILITY.md).

### Writes

Reboot and shutdown of one machine are the only writes of 1.0. The spec's "Writes" has the design.

- No upgrade, reset, machine configuration or etcd operation, and no force, staged upgrade or power cycle.
- A write is possible only inside a write window of one cluster, which a fresh authentication opens for 10 minutes. A reboot
  and a shutdown are each confirmed by typing the full hostname with its domain, as the list shows it.
- A write works only with a certificate whose Talos role allows it, `os:operator` or `os:admin`. With another one the action
  is shown as refused, in place. The import keeps recommending `os:reader`.
- A reboot or shutdown that would leave etcd without its quorum, or that takes the only control plane node away, is refused
  with its reason and nothing to confirm. A control plane node that poctos sent a write in the last 15 minutes counts as away
  until it is seen back, so a rolling reboot waits for each node.

## After 1.0 or never

None of these is part of 1.0, and some may never come:

| What | Note |
| --- | --- |
| Naming a cluster when it is imported | After 1.0 |
| Renaming a cluster in the app | After 1.0 |
| Upgrade of a machine | After 1.0. It can go badly wrong, so more experience with writes comes first. It gets its own section in the spec |
| Force, staged upgrade, power cycle | After 1.0 |
| A write that breaks etcd's quorum or takes the only control plane node, after a warning | After 1.0. Refused until then |
| A machine's changed boot id counts as "it was away" | After 1.0. It shortens a wait that is safe but long, and only from Talos 1.14 on |
| Confirming a reboot by holding its button | An idea. It needs a way for people who cannot hold a button |
| The key in the memory of a frozen process | A discussion after 1.0, see the spec's "Open questions" |
| Signing in through Omni | After 1.0 or never. It needs a SideroV1 key on the phone, a browser login to Omni and trust in Omni's web certificate, a second trust model. Until then an Omni context is refused with its reason |
| Reset of a machine | If it ever comes: only with the typed hostname and a second confirmation, never one tap |
| Applying or patching a machine config | |
| Bootstrap | |
| etcd operations: snapshot, defragmentation, removing a member | |
| Keystore-held Ed25519 keys | Waits for talos-kmp, where the signing comes after the library's 1.0, and for minSdk 33 (`docs/decisions/0001-talos-client-key-storage.md`) |
| iOS and desktop apps | |
| Encrypted export and import of the clusters | After 1.0. The demo cluster stays out of the export: every install can add its own |
| F-Droid | See "Distribution and signing" |

## Distribution and signing

| Channel | When | Signed with |
| --- | --- | --- |
| GitHub Releases, followed by Obtainium | Today. The signed 0.6.0 was installed through Obtainium on a phone; an update through it is not on record | poctos's release key (`docs/RELEASING.md`). It is not pock8s's key |
| Google Play | From 1.1.0 | Keys of its own: Play App Signing with app signing keys that Google generated, and a separate upload key (`docs/RELEASING.md`, "The keys of Google Play") |
| F-Droid | Later, without a date: F-Droid judged the project too new | The same release key. With a reproducible build (`docs/RELEASING.md`, "Reproduce a release") F-Droid can build the app from source and ship the APK that carries the same signature |
| IzzyOnDroid | Later | The same release key: it takes the APK of the GitHub release as it is |

GitHub Releases with Obtainium are the first-class channel. Google Play has poctos from 1.1.0 on, and F-Droid is to join later, with the signature of the
releases on GitHub.

Google Play has signing keys of its own; the release key is never handed to
Google, and the upload key is used for uploads to Play and for nothing else. The package name is the same as on the
other channels, without a suffix. So there are no updates across Play and the other channels. The reasons are
in [decision 0003](decisions/0003-google-play-with-its-own-key.md).

What follows from the different keys:

- An install from Play and an install from GitHub, Obtainium or F-Droid (once it exists) cannot update each other. Android refuses an
  update that is signed with another certificate.
- Switching the channel means uninstalling the app, and that deletes the vault and every imported cluster. pock8s
  has an export for this. poctos has none until after 1.0. Without it, switching means importing the talosconfigs again.
- The link to pock8s checks who signed pock8s before it sends. From 1.1.2 on it accepts pock8s's release certificate and the three
  that Google signs pock8s with. poctos 1.1.1 lacks the one that Android 16 and older see, and 1.1.0 and older know the release certificate
  alone: they call such a pock8s from Google Play signed by someone else.
- poctos has no app links today, and the link to pock8s needs none. If it gets one, its `assetlinks.json`
  lists every certificate: the release certificate and the Play app signing certificates. The upload key's
  certificate does not belong there; no installed app carries it.
- `SECURITY.md`, the install page of the website and `docs/RELEASING.md` name the release certificate and the three of Google Play, and say which
  channel uses which.
- Play takes an app bundle, and Google builds and signs the APKs from it. The check that two independent builds
  give identical APKs is about the APK on GitHub and, later, on F-Droid.

Android developer verification: the package names of pock8s and poctos are to be registered in 2027.

Imprint: one imprint page on johanneskueber.com serves the websites of pock8s and poctos. The footer of both sites
links to it.

## The reviews before 1.0

- Every step of the implementation got a review of its own.
- Before 1.0 the app had a security review, a UX/UI review and an architecture review. Every finding is decided: fixed,
  or accepted with a reason.
