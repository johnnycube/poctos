# poctos specification

poctos is a read-only admin browser for Talos Linux clusters on a phone. It is the sibling of pock8s and inherits
its security model, its design language and its engineering rules; where this spec is silent, pock8s's spec applies.
This document describes milestone 1 as built and the decisions behind it. The maintainer's task list tracks the tasks, and
`docs/ROADMAP.md` says what comes in which version on the way to 1.0.

## Summary and decision log

| Decision | Why |
| --- | --- |
| Read-only, by design and by code | A phone is easy to lose. poctos has no write call of the Talos API at all, so even an admin key cannot be misused through the app |
| Recommend `os:reader`, warn for more, never block | Reading needs nothing more. Blocking an admin talosconfig would only push users to copy the key elsewhere; a visible warning and the `talosctl config new --roles os:reader` command lead them to the safer key |
| The CA comes from the talosconfig and is the only trust anchor | Talos clusters have their own CA. Trust-on-first-use or system CAs would add a weaker path for no gain |
| The private key stays PEM, sealed in the vault | Talos issues Ed25519 client keys; the Keystore cannot hold them before API 33 and talos-kmp cannot sign with a Keystore Ed25519 key. See `decisions/0001-talos-client-key-storage.md` |
| Pull, not watch | apid answers single requests. Screens ask when they open, on refresh, every 30 s if the user wants, and after an unlock or a granted permission |
| One call per part of a screen | With `os:reader` some calls may be refused while others work; a refused etcd call must not blank the services |
| Gateway on the JVM target | talos-kmp's TLS uses Bouncy Castle JSSE on the JVM; Android consumes the JVM target, like pock8s's `data-kube` |
| Same modules, same rules as pock8s | Two apps, one way of working: the owner moves between them without relearning |
| Writes come in 0.6, and only three: reboot, shutdown, upgrade | Decided by the owner on 7 December 2026. Until 0.6 the first row holds as written. See "Decided for later versions" and `docs/ROADMAP.md` |

## Product scope

### Principles

- Read-only, secure by default, nothing hidden: a node or a call that fails shows its failure in its place.
- Status is never colour alone: the six `HealthState`s of pock8s, each with its own glyph.
- Tablets are first class: compact, medium and expanded layouts from the window size class.
- Text from a machine (hostnames, service messages, conditions, etcd alarms) is untrusted and drawn through
  `UntrustedText`.

### Milestone 1

In: talosconfig import from file or clipboard, contexts, review with role advice; app lock and vault as in pock8s;
Home with the clusters, member list, machine screen; refresh; dock, rail and breadcrumb; light and dark; debug demo
clusters. Released as 0.1.0: a signed APK on GitHub Releases, built by the release workflow as in pock8s
(`docs/RELEASING.md`).

Not in milestone 1: logs and dmesg, any write (reboot, upgrade, reset, apply config), Kubernetes integration, QR
import, store listings, iOS, desktop and web apps.

## UX and navigation

### Routes

The drill stack of pock8s (`DrillStack`, saved as JSON in the shell's `SavedStateHandle`) with four routes:

| Route | Screen |
| --- | --- |
| `Home` | The clusters: name, role advice, endpoints, certificate expiry; remove with a confirmation |
| `AddCluster` | The import: source, contexts, review |
| `Members(cluster)` | The machines of a cluster |
| `Machine(cluster, node, hostname, controlPlane)` | One machine |

Opening a machine from the list drills; opening another one while a machine is on top replaces it, so Back always
returns to the list. A single imported cluster opens its members; several go to Home.

### Import

1. **Source.** "Open file" (the system document picker, read-only, at most 256 KiB, strict UTF-8) or "Paste from
   clipboard" (the clipboard is cleared right after reading it). The screen recommends a read-only certificate and
   shows `talosctl config new poctos-talosconfig --roles os:reader`.
2. **Contexts.** One row per context with its role advice, endpoints and issues. The current context is preselected
   when it can be imported, else the only importable one. A context with a blocking issue says why and cannot be
   chosen.
3. **Review.** Per chosen context: role advice, roles, endpoints, nodes (or "the endpoint answers"), the full SHA-256
   fingerprint of the CA, certificate subject, expiry and key type, and the non-blocking issues. The user compares the
   fingerprint if they know it, then imports.

Issues found by the reader (`ImportIssue`):

| Blocks the import | Warns only |
| --- | --- |
| no endpoints, an endpoint or node that is not a host, no CA or an unreadable CA, no certificate or an unreadable one, no key, an unsupported or encrypted key, a key that does not belong to the certificate, a certificate not issued by the context's CA | expired, not yet valid, a cluster with this name and CA already imported |

Role advice (`RoleAdvice`), from the certificate's subject organizations:

| Advice | Roles | Shown |
| --- | --- | --- |
| Read-only | only `os:reader` | Recommended, lock glyph |
| More than read | `os:operator`, `os:etcd:backup` | Warning box: the key could change machines |
| Admin | `os:admin`, `os:impersonator` | Warning box: the key could reset or wipe the cluster; still importable |
| No role | none of the above | Failed box: every call will be refused |

The talosconfig text and the preview with its keys live only in the import ViewModel's memory, never in a
`SavedStateHandle`. The ViewModel forgets them when the app locks or the import leaves the stack.

### Member list

The members come from discovery on the cluster's first node (or the endpoint when the talosconfig names no node),
control plane first, then by hostname. Each row shows hostname, role, address and OS version, and that machine's
own status, asked of every machine at once: an answer, "Asking" with a spinner, or the node's failure. The open
machine is marked on wide windows.

### Machine screen

Sections, each with its own answer or failure: status (stage, ready, unmet conditions), version (tag, architecture,
platform, short SHA), memory (used of total, with a bar and the percentage in words) and load (1, 5, 15 minutes),
services (unhealthy first, with the health message), and on control plane nodes etcd (this member's status, leader
or follower or learner, database size, raft index and term, alarms, and the member list). A worker is never asked
for etcd.

### Refresh

Pull to refresh and a refresh button on both screens. "Every 30 s" turns on a periodic refresh while the screen is
in the composition; the choice is saveable state and survives recreation. A locked app shows the lock screen
instead, so nothing polls behind it. After an unlock or a granted local network permission every screen loads again
by itself. A refresh keeps the shown content, dimmed, until the answer replaces it.

### Context chrome and layout

As in pock8s, with the cluster and the node as the two context values: a dock with a home button, the cluster chip
(with its role marker) and the node chip on compact and medium windows; a rail with the clusters and a breadcrumb on
expanded ones. Medium and expanded windows show the machine beside the member list. The status language, the
activity indicator (400 ms delay, 500 ms minimum, placeholders in the rows' geometry) and the themes are pock8s's;
the app follows the system's light or dark setting.

## Architecture

### Layers

The dependency rule of pock8s, enforced by `checkModuleDependencies`: features and adapters depend on `domain`,
never on each other; only `data-talos` knows `talos-kmp`; `domain-testing` reaches the app only in debug builds.

### Ports

| Port | Adapter |
| --- | --- |
| `ClusterRepository` | `SqlClusterRepository` (`data-db`) |
| `CredentialVault` | `KeystoreCredentialVault` (`data-vault`) |
| `TalosconfigReader` | `TalosconfigImport` (`data-talos`) |
| `ClusterSessionFactory` | `TalosSessionFactory` (`data-talos`); in debug behind `DemoClusterSessionFactory` |
| `LocalNetworkAccess` | `AndroidLocalNetworkAccess` (`app-android`) |
| `IdGenerator`, `Clock` | `AppGraph` |

### Sessions

`DefaultClusterSessions` opens at most three sessions, evicting the least recently used one. Opening one checks the
local network permission for every endpoint first, then builds the session with a lazy identity loader, so the
vault is read only when a session is built. Lock disposes every session (dropping the decrypted key) and refuses new
ones until the unlock; `revision` moves on unlock and on a granted permission. A session is pull-based: every read
is one apid call with a 10 s timeout.

### Transport

talos-kmp speaks gRPC over HTTP/2 to apid on port 50000 with mutual TLS 1.3: the client certificate and key of the
context, and the context's CA as the only trust anchor. Bouncy Castle's JSSE does the handshake because Android's
Conscrypt has no Ed25519. Endpoints and nodes are routed as talosctl does: the request goes to an endpoint, the
`node` metadata selects the machine. Every `TalosException` maps to one `TalosFailure` in `data-talos`; server
messages are capped at 300 characters and shown as untrusted text.

Not met yet: the client offers TLS 1.2 as well and completes a handshake with a TLS 1.2-only server; P2-15 makes
TLS 1.3 the minimum.

## Security model

pock8s's model, minus what does not apply to a read-only Talos browser:

| Threat | Control |
| --- | --- |
| Lost or stolen device | Vault encrypted with AES-256-GCM; the key sits in the Android Keystore (StrongBox or TEE; software only in debuggable builds) and needs strong biometrics or the device credential for every unlock, through BiometricPrompt with a `CryptoObject`. The database is encrypted with SQLCipher |
| Unlocked phone in other hands | App lock on every new process, on screen off and device lock, and after 60 seconds in the background on the monotonic clock. An unlock waits for the last lock's cleanup |
| A key that can do too much | Read-only app; `os:reader` recommended at the first step; admin and operator certificates warned in the review |
| Man in the middle | Mutual TLS 1.3, the talosconfig's CA as the only trust anchor; no system CA, no user CA, no trust-on-first-use, no "continue anyway" |
| Shoulder surfing and screenshots | `FLAG_SECURE` on every window; the recents preview is blank |
| The talosconfig itself | Read once into memory; the clipboard is cleared after a paste; never stored whole, never in saved state, forgotten on lock |
| Cloud and device backups | Android backup and device transfer excluded for all app data |
| Malicious app on the device | Only the launcher activity is exported, with an empty task affinity. Overlays of other apps hidden on API 31+, obscured taps rejected on the lock screen. Cleartext refused by the network security config |
| Hostile content from a machine | Hostnames, messages and alarms drawn as text through `UntrustedText`, never as markup, with a length cap |
| Data at rest | The database holds cluster metadata only: name, endpoints, nodes, CA, roles, certificate expiry, key type. No key, no machine data |
| Privacy | No analytics, no crash upload, no account; release builds strip `android.util.Log` |
| Supply chain | Gradle dependency verification with SHA-256 for every artifact, talos-kmp included; actions pinned by SHA |

Android 17's local network permission is asked, with an explanation, before the first connection to a host on the
LAN; a refusal shows "Grant access" or "Open settings" in place of the content.

## Persistence

SQLDelight schema v1 under SQLCipher with one table, `cluster`: id, name, endpoints, nodes, CA PEM, CA SHA-256,
roles, certificate expiry, key algorithm, added at. Lists are stored one per line; CHECK constraints keep the values
in range. The vault holds one entry per cluster: the client certificate PEM and the private key PEM. Removing a
cluster disposes its session, deletes its vault entry, then its row. Resetting the vault after an invalidated key
removes the clusters too, because they cannot connect without their keys.

## Test strategy

- Domain and ViewModels in `commonTest` with hand-written fakes (`domain-testing`), no mocking library.
- The gateway in `jvmTest` against `FakeApid`, a real HTTP/2 TLS 1.3 server with an Ed25519 CA generated in the test
  (`TestPki`). `LiveTalosTest` runs against a throwaway cluster only when `POCTOS_IT_TALOSCONFIG` is set.
- Every screen in Roborazzi screenshots at compact, medium and expanded width, light and dark, goldens committed;
  UI behaviour in desktop Compose UI tests; saveable state with `RecreationTester`.
- Android platform code with Robolectric (offline, framework jars verified by Gradle); the vault, the database and
  the lock with instrumented tests on an emulator with a PIN.

## Tech stack

The versions of pock8s (`gradle/libs.versions.toml`): Kotlin, Compose Multiplatform, Metro, SQLDelight with
SQLCipher, kotlinx.coroutines and serialization, Roborazzi, Robolectric. talos-kmp as an included build, with Wire,
OkHttp and Bouncy Castle; releases are built against the talos-kmp tag in `.github/talos-kmp-ref` (v0.1.1 for poctos
0.1.0). minSdk 30, targetSdk 37.

## Decided for later versions

Decided by the owner on 7 December 2026. `docs/ROADMAP.md` has the versions, the distribution plan and the gate for
1.0. Nothing in this section is built; each item gets its own section in this spec when it is.

- **Logs and dmesg** come in 0.3 (P2-2), once talos-kmp follows streams.
- **More to read** comes in 0.4 (P3-1 to P3-6): disks, network links, addresses and mounts as `talosctl get` shows
  them, cluster health, and warnings for expiring certificates and version skew.
- **The link to pock8s, QR import, and Omni and proxy endpoints** come in 0.5 (P2-8, P2-4, P2-11).
- **Writes** come in 0.6 (P2-3). The scope is reboot, shutdown and upgrade, and nothing else. A write is possible
  only inside a time-limited write window that a fresh authentication opens, as in pock8s, and only with a
  certificate whose Talos role allows that call (`os:operator` or `os:admin`; which call needs which is settled in
  the write spec section). Their spec section is written before any write code.
- **After 1.0 or never:** reset of a machine, and if it ever comes only with the typed hostname and a second
  confirmation; applying or patching a machine config; bootstrap; etcd operations (snapshot, defragmentation,
  removing a member); a Keystore-held Ed25519 key (P2-6, decision 0001); iOS and desktop apps (P2-12).
- **Distribution:** GitHub Releases with Obtainium and F-Droid are the first-class channels, F-Droid with 1.0
  through reproducible builds, and both carry the owner's signature. Google Play is not part of 1.0. It can follow
  later with its own signing key and the same package name; the release key is never handed to Google, so there
  are no updates across Play and the other channels.
- **The repositories become public with 0.2.0,** poctos together with talos-kmp, after a history audit.

## Open questions

- Logs and dmesg: how the viewer follows pock8s's, and how much to keep in memory.
- Which of reboot, shutdown and upgrade Talos allows to `os:operator` and which only to `os:admin`; how long the
  write window stays open (pock8s: 10 minutes).
- Omni and talosconfigs whose contexts use proxy endpoints: import them, or refuse them with a reason.
- How the link to pock8s names the same cluster there.
- Cluster health: computed from what poctos already reads, or asked from the health check of the Talos API. The
  warning period for certificates, and which version skews count.
- Export and import of the clusters (P2-13): not specified and not placed in a version. It is what would move a
  setup between an install from Google Play and one from GitHub or F-Droid.
