# Roadmap to 1.0

The order in which poctos grows from the read-only browser of 0.1 into version 1.0. The versions are a sequence,
not dates: a version ships when its backlog rows pass their acceptance tests. `docs/spec.md` describes what is built
and what is decided; the maintainer's task list holds the rows named here with their acceptance tests and status.

Every minor version is a signed tag and release notes in `docs/releases/`; from 1.0 on also the website with the guide for
that version, which stays there beside the guides of later ones. `docs/RELEASING.md` has the steps for the tag and the
release.

## Versions

| Version | Theme | Backlog rows | What ships | Needs first |
| --- | --- | --- | --- | --- |
| 0.1 | Read-only browser | P1-1 to P1-17, R1-1 to R1-3 | Released as 0.1.0. Talosconfig import with role advice, vault and app lock, members, the machine screen with services and etcd, refresh. 0.1.1, a release for testing on a phone, adds what was done since: the narrower keep rules and long machine titles of 0.2 (P2-5, P2-7), the sibling look (P2-18), the licence texts in the APK (P2-19), Home's Manage mode (P2-21), the tablet layouts (P2-22), the lock that cancels the requests in flight (P2-23), the corrected texts on what invalidates the vault key (P2-14), and TLS 1.3 alone through talos-kmp v0.2.0 (P2-15). 0.2.0 adds early the logs of 0.3 (P2-2), the reading of 0.4 (P3-1 to P3-6), the reboot and shutdown of 0.6 (P2-3) and the licence screen of 1.0 (P2-20), built against talos-kmp v0.3.1. 0.3.0 adds the member list's sort kept across a restart and the empty states (P9-7), the lock on return after the device slept (P1-11) and the confirmations that only the sheet can make, by the compiler (P2-30), on the same talos-kmp v0.3.1. 0.5.0 ships the 0.5 row below, built against talos-kmp v0.4.0. 0.5.1, the current release, is fixes only: the unlock prompt after the clipboard's clear and never with the screen off (P1-11), the scanner's camera released at once (P2-4), the log's copy notice (P2-2) and the keyboard asked not to learn two fields (P2-3), built against talos-kmp v0.4.1 | |
| 0.2 | Proven on a phone | P2-1, P2-5, P2-7, P2-10 (the Obtainium part) | The release build checked on a real device with a hardware-backed Keystore. Narrower Bouncy Castle keep rules, so a smaller APK. Long machine titles shown whole on a phone. Obtainium set up and tried | |
| 0.3 | Logs | P2-2 | Released early in 0.2.0: logs and dmesg of a machine and of a service: follow, pause, filter, a bounded buffer | talos-kmp: followed streams (logs, dmesg), in v0.2.0 |
| 0.4 | More to read | P3-1 to P3-6 | Released early in 0.2.0: disks, mounts and network of a machine as `talosctl get` shows them, each on its own screen. Cluster health, certificate warnings and the version skew on the member list. "Every 30 s" keeps asking through connection failures (Q56) | talos-kmp: resource get and list, merged |
| 0.5 | Bridges | P2-8, P2-4, P2-11 | Released as 0.5.0: open the same cluster in pock8s. QR import of a talosconfig. Omni and proxy endpoints: an Omni context is refused with its reason (Q144), endpoints behind a proxy that passes TCP through work, and a name missing from the node's certificate is said as such | talos-kmp v0.4.0: how a context signs in, `ServerNameMismatch`, URL endpoints dialled at 443 (Q145), the system proxy documented |
| 0.6 | Writes behind a window | P2-3 | Released early in 0.2.0: reboot and shutdown of a machine, and nothing else. Only inside a time-limited write window that a fresh authentication opens. Only with a certificate whose Talos role allows that call | Its own spec section. talos-kmp: the write calls reboot and shutdown |
| 1.0 | Release | P9-1 to P9-4, P9-3 without its Play listing, P9-6, P9-8 to P9-11, P2-24, P2-31, P2-32, P2-33 | The accessibility, large font and tablet pass, with a hardware keyboard and a trackpad. The performance budget. The reproducible build. An import that a lock cut short says what it stored, and a lock closes the write window's prompt. The About page. The complete guide, on a website that starts at 1.0. The repository ready to be public | talos-kmp 1.0 (proposed). The gate below |

Releases are numbered for what they add, not by these rows (the owner's decision Q85 of 9 December 2026; for 0.3.0
the owner asked for new minor releases): poctos 0.3.0 is not the 0.3 row, whose logs 0.2.0 already has; what it adds
is in the 0.1 row. There was no poctos 0.4.0: the owner decided the number 0.5.0 for the release that ships the 0.5
row, the bridges, so there the number and the row agree. 0.5.1 is a patch release with fixes and no row of its own.
0.6.0 ships early parts of the 1.0 row (P2-24, P2-31, P2-32, P9-8, P9-9), not the 0.6 row, which 0.2.0 has.
Still open after it: the step-by-step check on a real phone and Obtainium of 0.2 (P2-1, P2-10), what else was not tried
on a phone (`docs/releases/v0.5.1.md`; the QR import was, on 15 December 2026) and the release rows of 1.0.

Which Talos versions the app can talk to follows the library: see `../talos-kmp/docs/COMPATIBILITY.md`.

Not placed in a version yet:

- P2-9, the vault device test: its wrong assertion is gone, and one run with a fingerprint enrolled is left.
- P2-17, a signal when a fingerprint was enrolled, to be judged in the security review before 1.0.
- P2-25, etcd's `NOSPACE` and `CORRUPT` alarms as a failure, once their text was seen on a throwaway cluster.

### 0.2

The repository stays private (Q84, decided by the owner on 8 December 2026) until the owner makes it public at v1.0.0
(Q151, 15 December 2026). Until then the notes "while the repository is private" on the website stay.

### Writes

0.6 is the first version that changes a machine; its reboot and shutdown are released early in 0.2.0. Before
them, no write call of the Talos API existed in the app. The
spec section "Writes" in `docs/spec.md` settles what follows.

Decided by the owner:

- The scope is two calls: reboot and shutdown. poctos 1.0 writes = reboot, shutdown. The upgrade was the third until
  the owner took it out on 8 December 2026 (Q66): "this is a potential for disaster...put it in the backlog after
  v1.0.0, we need more experience before implementation of such a function". It is under "After 1.0 or never".
- Force, the staged upgrade and the power cycle are not part of 1.0 either (Q68, 8 December 2026): "backlog after 1.0".
- A reboot or shutdown that would leave etcd without its quorum, or that takes the only control plane node away, is
  refused with its reason and nothing to confirm (Q67, 8 December 2026: "same as q66"). A control plane node poctos
  sent a reboot or shutdown in the last 15 minutes counts as away until it is seen back, so a rolling reboot waits
  for each node (from the review of 9 December 2026). Allowing a refused write after a warning is under "After 1.0
  or never".
- One write window per cluster (Q64, 8 December 2026); a reboot and a shutdown are each confirmed by typing the full
  hostname with its domain, as the list shows it (Q65, 8 December 2026, for the shutdown; Q159, 16 December 2026, for the
  reboot, "for now"; until 0.5.1 a reboot was held for a second).
- A write is possible only inside a write window. The window is time-limited and opens with a fresh authentication,
  as pock8s's write window does.

What follows, and what the spec section settles:

- A write works only with a certificate whose Talos role allows that call: `os:operator` or `os:admin`. Which call
  needs which is settled in the write spec section. With a certificate that may not make a call, the action is
  shown as refused, in place.
- The import keeps recommending `os:reader`. A user who wants writes imports a stronger certificate on purpose and
  still sees the warning.
- The spec section for writes is written and reviewed before any write code (`CONTRIBUTING.md`, product rules).

## After 1.0 or never

Decided by the owner. None of these is part of 1.0, and some may never come:

| What | Note |
| --- | --- |
| P2-26, upgrade of a machine | After 1.0. Decided by the owner on 8 December 2026 (Q66): "this is a potential for disaster...put it in the backlog after v1.0.0, we need more experience before implementation of such a function". Built in P2-3 and taken out before any release |
| P2-27, force, staged upgrade, power cycle | After 1.0. Decided by the owner on 8 December 2026 (Q68) |
| P2-28, a write that breaks etcd's quorum or takes the only control plane node, after a warning | After 1.0. Refused until then; decided by the owner on 8 December 2026 (Q67): "same as q66" |
| P2-37, a changed boot id counts as a departure | After 1.0, decided on 16 December 2026. It shortens a hold that is safe but long, and only from Talos 1.14 on |
| Signing in through Omni | After 1.0 or never. Decided by the owner on 11 December 2026 (Q144). It needs a SideroV1 key on the phone, a browser login to Omni and trust in Omni's web certificate, a second trust model. Until then an Omni context is refused with its reason |
| Reset of a machine | If it ever comes: only with the typed hostname and a second confirmation, never one tap |
| Applying or patching a machine config | |
| Bootstrap | |
| etcd operations: snapshot, defragmentation, removing a member | |
| P2-6, Keystore-held Ed25519 keys | Waits for talos-kmp, where the signing comes after the library's 1.0, and for minSdk 33 (`docs/decisions/0001-talos-client-key-storage.md`) |
| P2-12, iOS and desktop apps | |
| P2-13, encrypted export and import of the clusters | After 1.0. Decided by the owner on 15 December 2026 (Q149) |
| P9-3, its Play listing only | Google Play. Not part of 1.0 by the owner's decision of 7 December 2026; it can follow later, see "Distribution and signing" |

## After the repositories go public

Decided by the owner on 15 December 2026 (Q151): the owner makes the repository public at v1.0.0, and nobody else does;
until then it stays private. Texts, links and documents are written for a public repository from now on (P9-11). A
release before 1.0 says that poctos is licensed under the Apache License 2.0 and that the source is still to be
published; the About page of 1.0 (P9-9) may call it open source.

| Backlog row | What |
| --- | --- |
| P9-5 | F-Droid metadata and onboarding. Not part of 1.0 (Q90, 9 December 2026); it waits for the repository to go public |

## Distribution and signing

Decided by the owner on 7 December 2026.

| Channel | When | Signed with |
| --- | --- | --- |
| GitHub Releases, followed by Obtainium | Today; Obtainium is tried in 0.2 (P2-10) | The owner's release key for poctos (`docs/RELEASING.md`). It is not pock8s's key |
| F-Droid | After the repositories go public (P9-5). Not part of 1.0 | The same release key. With a reproducible build (P9-3; `docs/RELEASING.md`, "Reproduce a release") F-Droid can build the app from source and ship the APK that carries the owner's signature |
| Google Play | Not part of 1.0. It can follow later | A key of its own: Play App Signing with an app signing key that Google generates, and a separate upload key |

GitHub Releases with Obtainium are the first-class channel today, and F-Droid joins it once the repository is public.
Both carry the owner's signature.

Google Play is not part of 1.0. If it follows, it gets its own signing key; the release key is never handed to
Google, and the upload key is used for uploads to Play and for nothing else. The package name is the same as on the
other channels, without a suffix. So there are no updates across Play and the other channels.

What follows once there is a Play listing:

- An install from Play and an install from GitHub, Obtainium or F-Droid (once it exists) cannot update each other. Android refuses an
  update that is signed with another certificate.
- Switching the channel means uninstalling the app, and that deletes the vault and every imported cluster. pock8s
  has an export for this (its M8-4). poctos has none: P2-13 is the row for it, and it comes after 1.0
  (Q149, 15 December 2026). Without it, switching means importing the talosconfigs again.
- The link to pock8s (P2-8) checks pock8s's release certificate before it sends. A pock8s on Google Play carries
  another one, so poctos needs that certificate added before the listing, or it calls that pock8s signed by someone else.
- poctos has no app links today, and the link to pock8s needs none. If it gets one, its `assetlinks.json`
  lists every certificate: the release certificate and the Play app signing certificate. The upload key's
  certificate does not belong there; no installed app carries it.
- `SECURITY.md` and the Security and install pages of the website say today that every release is signed with the
  same key. With a Play listing they name both certificates and which channel uses which, and so does
  `docs/RELEASING.md`.
- Play takes an app bundle, and Google builds and signs the APKs from it. The check of P9-3, two independent builds
  giving identical APKs, is about the APK on GitHub and, later, on F-Droid.

Android developer verification: the owner registers both package names, pock8s's and poctos's, before 1 March 2027.

Imprint: one imprint page on johanneskueber.com serves the websites of pock8s and poctos. The footer of both sites
links to it.

## The gate for 1.0

### The owner's rule

It holds for pock8s, poctos, kube-kmp and talos-kmp.

- Every implementation step gets an independent review.
- Before `v1.0.0` the app gets a security review, a UX/UI review and an architecture review.
- The results are shown to the owner. There is no `v1.0.0` before all three are in and the owner has decided.

The reports go to `docs/reviews/`.

### Exit criteria (proposed with the roadmap)

- The acceptance test of every 1.0 row is green in CI. "Every 1.0 row" means every backlog row of the versions
  above, 0.2 to 1.0, not what is listed under "After 1.0 or never".
- The release build is verified on a real phone and on a tablet.
- TalkBack, large fonts, split screen and rotation are checked (P9-1).
- Cold start takes less than 1.5 seconds on a mid-range phone (P9-2). pock8s's list figure, 5,000 rows at 60 fps,
  is pock8s's.
- Two independent builds give identical APKs (P9-3).
- Every finding of the reviews is decided by the owner: fixed, or accepted with a reason.
- The guide covers every feature (P9-4).
- talos-kmp is at 1.0 with a frozen API before the app's 1.0 (`../talos-kmp/docs/ROADMAP.md`).
