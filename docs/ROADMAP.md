# Roadmap to 1.0

The order in which poctos grows from the read-only browser of 0.1.0 into version 1.0. The versions are a sequence,
not dates: a version ships when its backlog rows pass their acceptance tests. `docs/spec.md` describes what is built
and what is decided; the maintainer's task list holds the rows named here with their acceptance tests and status.

Every minor version is a signed tag, release notes in `docs/releases/` and the website with the guide for that
version. `docs/RELEASING.md` has the steps for the tag and the release.

## Versions

| Version | Theme | Backlog rows | What ships | Needs first |
| --- | --- | --- | --- | --- |
| 0.1 | Read-only browser | P1-1 to P1-17, R1-1 to R1-3 | Released as 0.1.0. Talosconfig import with role advice, vault and app lock, members, the machine screen with services and etcd, refresh | |
| 0.2 | Proven on a phone | P2-1, P2-5, P2-7, P2-10 (the Obtainium part) | The release build checked on a real device with a hardware-backed Keystore. Narrower Bouncy Castle keep rules, so a smaller APK. Long machine titles shown whole on a phone. Obtainium set up and tried | |
| 0.3 | Logs | P2-2 | Logs and dmesg of a machine and of a service: follow, pause, filter, a bounded buffer | talos-kmp: followed streams (logs, dmesg) |
| 0.4 | More to read | P3-1 to P3-6 | Disks, network links, addresses and mounts as `talosctl get` shows them. Cluster health. Warnings for certificates that expire and for version skew | talos-kmp: resource get and list |
| 0.5 | Bridges | P2-8, P2-4, P2-11 | Open the same cluster in pock8s. QR import of a talosconfig. Omni and proxy endpoints: imported, or refused with a reason | |
| 0.6 | Writes behind a window | P2-3 | Reboot, shutdown and upgrade of a machine, and nothing else. Only inside a time-limited write window that a fresh authentication opens. Only with a certificate whose Talos role allows that call | Its own spec section. talos-kmp: the write calls reboot, shutdown and upgrade |
| 1.0 | Release | P9-1 to P9-4 | The accessibility, large font and tablet pass. The performance budget. The reproducible build, the F-Droid metadata and the Play listing. The complete guide | talos-kmp 1.0. The gate below |

Which Talos versions the app can talk to follows the library: see `../talos-kmp/docs/COMPATIBILITY.md`.

Not placed in a version yet:

- P2-9, the vault device test that fails on the emulator's software KeyMint.
- P2-13, encrypted export and import of the clusters. See "Distribution and signing" for why it matters.

### Writes

0.6 is the first version that changes a machine. Until then the product rule stands: no write call of the Talos API
exists in the app.

Decided by the owner:

- The scope is three calls: reboot, shutdown and upgrade.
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
| Reset of a machine | If it ever comes: only with the typed hostname and a second confirmation, never one tap |
| Applying or patching a machine config | |
| Bootstrap | |
| etcd operations: snapshot, defragmentation, removing a member | |
| P2-6, Keystore-held Ed25519 keys | Waits for talos-kmp, where the signing comes after the library's 1.0, and for minSdk 33 (`docs/decisions/0001-talos-client-key-storage.md`) |
| P2-12, iOS and desktop apps | |

## Distribution and signing

| Channel | When | Signed with |
| --- | --- | --- |
| GitHub Releases, followed by Obtainium | Today; Obtainium is tried in 0.2 (P2-10) | poctos's release key (`docs/RELEASING.md`). It is not pock8s's key |
| F-Droid | With 1.0 (P9-3) | The same release key. The build is reproducible, so F-Droid can build the app from source and ship the APK that carries the project's signature |
| Google Play | With 1.0 (P9-3) | A key of its own: Play App Signing with an app signing key that Google generates, and a separate upload key |

Decided by the owner: Google Play gets its own signing key. The release key is never handed to Google. The upload
key is used for uploads to Play and for nothing else.

What follows from two certificates:

- An install from Play and an install from GitHub, Obtainium or F-Droid cannot update each other. Android refuses an
  update that is signed with another certificate.
- Switching the channel means uninstalling the app, and that deletes the vault and every imported cluster. pock8s
  has an export for this (its M8-4). poctos has none: P2-13 is the row for it, it is open and not placed in a
  version. Without it, switching means importing the talosconfigs again.
- poctos has no app links today. If it gets one, for example for the link to pock8s (P2-8), its `assetlinks.json`
  lists every certificate: the release certificate and the Play app signing certificate. The upload key's
  certificate does not belong there; no installed app carries it.
- `SECURITY.md` and the Security and install pages of the website say today that every release is signed with the
  same key. With the Play listing they name both certificates and which channel uses which, and so does
  `docs/RELEASING.md`.
- Play takes an app bundle, and Google builds and signs the APKs from it. The check of P9-3, two independent builds
  giving identical APKs, is about the APK on GitHub and F-Droid.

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
