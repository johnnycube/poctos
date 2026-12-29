<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="branding/poctos-lockup-dark.svg">
    <img src="branding/poctos-lockup.svg" alt="poctos" width="360">
  </picture>
</p>

# poctos

An admin browser for [Talos Linux](https://www.talos.dev) clusters on a phone, read-only but for reboot and shutdown
behind a write window. The sibling of [pock8s](https://pock8s.johanneskueber.com/), with the same security model
and the same design: pock8s looks at Kubernetes, poctos looks at the machines underneath.
Android first. Kotlin Multiplatform, Compose Multiplatform.

Website and user guide: <https://poctos.johanneskueber.com>

> [!WARNING]
> poctos can reboot and shut down real machines. You are responsible for what you do with it. Try it on a non-production
> cluster first, and use a read-only (os:reader) talosconfig unless you need more. poctos is provided as is, without
> warranty. It is developed with the best intentions and with security in mind, but no guarantees are given.

poctos is an unofficial app. It is not affiliated with or endorsed by Sidero Labs or the Kubernetes project.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="feature-shell/screenshots/home/compact-dark.png">
    <img src="feature-shell/screenshots/home/compact-light.png" alt="Clusters: basement can change machines and its certificate expires soon, garage-admin can reset the cluster and its certificate has expired, homelab is read-only" width="30%">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="feature-machines/screenshots/members/compact-dark.png">
    <img src="feature-machines/screenshots/members/compact-light.png" alt="Machines of a cluster: its health is Warning, two control plane machines are ready, one cannot be reached, one worker is still asked and one has an unhealthy kubelet" width="30%">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="feature-machines/screenshots/machine-long-hostname/compact-dark.png">
    <img src="feature-machines/screenshots/machine-long-hostname/compact-light.png" alt="One control plane machine: running and ready, with nine running services, then etcd" width="30%">
  </picture>
</p>

## Status: 1.1.1

poctos reads Talos machines through their API (apid), and can reboot or shut down one machine inside a write
window. Signed APKs are attached to the [GitHub Releases](https://github.com/johnnycube/poctos/releases); Obtainium
can follow them. Check the signing certificate before installing, see
[SECURITY.md](SECURITY.md#verifying-a-release). From 1.1.0 on poctos is on Google Play too, signed by Google with other keys; the two
cannot update each other.

What it does:

- **Import a talosconfig** from a file, the clipboard (cleared after reading it) or a QR code: one code with the
  talosconfig as plain text, scanned with the camera, which is asked for only then; no picture is stored. Choose its
  contexts, then review each one before anything is stored: endpoints, nodes, the full SHA-256 fingerprint of the
  cluster CA, the certificate's expiry and key type, and what its Talos roles allow. A context that signs in
  through Omni is refused with that reason; an endpoint written as `https://talos.example` goes to port 443, as
  `talosctl` sends it.
- **Demo cluster:** six made-up machines inside the app, to look at poctos without a Talos cluster. It needs no certificate and
  no network. It comes only when you tap **Try the demo cluster**, and its screens say that it is the demo.
- **Read-only certificates recommended.** For everything but reboot and shutdown a certificate with the `os:reader`
  role is all poctos needs, and the safest one to keep on a phone. An `os:admin` or `os:operator` certificate gets a
  visible warning but can still be imported; register the cluster twice to keep one of each. Create a reader
  talosconfig from an admin one with

  ```
  talosctl config new poctos-talosconfig --roles os:reader
  ```

- **Pinned CA, mutual TLS:** every connection trusts exactly the CA of the imported talosconfig and authenticates
  with the client certificate. No system or user CA is ever trusted for a cluster. TLS 1.3 only, as Talos speaks
  it: an endpoint that offers only TLS 1.2 is refused and named as such.
- **Vault and app lock** exactly as in pock8s: the client key lives in an AES-256-GCM vault whose Keystore key needs
  strong biometrics or the device credential for every unlock. The local database is encrypted with SQLCipher. The
  app starts locked and locks again after 60 seconds in the background, on screen off, and before it shows anything
  when the phone slept while it was away. A lock cancels every read in flight and closes the connections;
  a write already on its way goes on. No request starts until you unlock.
- **Machines:** a cluster's members from discovery, each with its own status. A machine shows its status and unmet
  conditions, Talos version, memory and load, its services with unhealthy ones on top, and on control plane nodes
  the etcd member status and member list. A node or a call that fails says so in its place; nothing is hidden. An
  endpoint whose name the node's certificate lacks is named, with what to add to `machine.certSANs`.
- **Open in pock8s:** the member list shows the address of the cluster's Kubernetes API and hands it, and nothing
  else, to a pock8s signed by its developer or, from Google Play, by Google for it, when you tap. On Android 16 and
  older, poctos 1.1.1 and older accept only the pock8s from GitHub; on newer versions, 1.1.0 and older do. pock8s 0.4.0
  and newer open the cluster with that address; an older pock8s is opened without one. pock8s is public on GitHub.
- **More to read:** disks, mounts, network links and addresses of a machine as `talosctl get` shows them; the
  cluster's health above the member list, with etcd's quorum; warnings for client certificates and CAs that run out
  and for machines on different Talos versions.
- **Logs:** a service's log and the kernel log of a machine, followed as `talosctl logs -f` and `talosctl dmesg -f`
  do, with pause, filter and wrap. Lines stay in memory only; a copy is marked sensitive and leaves the clipboard
  after a minute, on lock and as the screen goes off, if nothing else was copied since. Android lets poctos look at
  the clipboard only while it is in front, so a clear that falls due while you are in another app happens the moment
  you are back in poctos.
- **Reboot and shut down** one machine at a time, with an `os:operator` or `os:admin` certificate, only inside a
  10-minute write window your fingerprint or screen lock opens. Each is confirmed by typing the machine's
  hostname; a write is refused when, by what the control plane nodes answer, it would cost
  etcd its quorum, and when poctos cannot tell. Every write is checked again
  right before it leaves and recorded in an action log on the phone.
- **Refresh** by pulling down, by button, by itself after an unlock, and every 30 seconds while a screen is open if
  you turn that on.
- **Adaptive shell:** a dock with the cluster and node on phones, a rail and breadcrumb on tablets. Where there is
  room the member list is a table you sort by its columns, and the machine opens beside it, in two columns where it
  has the room. Each cluster keeps its sort when poctos starts again. An empty list or pane says why it is empty and
  offers what helps. Light and dark follow the system.
- **Hardware keyboard, mouse and trackpad:** everything is reached with Tab, the arrow keys and Enter; a few shortcuts go
  to the log's filter, refresh and open a cluster, and Android's shortcut overview lists them. No key reboots or shuts down
  a machine, removes a cluster or unlocks poctos.
- **Manage on Home:** removing a cluster is behind **Manage**, and asks first. **About** at the foot of Home says
  what poctos is and who makes it, links its website, privacy policy and source in the browser, and opens **Licences**, the licence of
  everything inside the app.
- **Settings** at the foot of Home: rows and keys Compact or Large, which makes every line of a log at least 48 dp high.
- **Without a setting:** no account, no analytics, no crash upload, screenshots and screen recording blocked, taps
  through overlays refused on the lock screen.

What it does not do yet:

- No upgrade, reset or apply config; upgrading Talos may come later.
- No Kubernetes view; that is pock8s, which the member list opens.
- No sign-in through Omni; a talosconfig with a client certificate works.
- No iOS, desktop or web app. The shared modules are Kotlin Multiplatform and build for Android and the JVM, where their
  tests and screenshots run.
- Not on F-Droid or IzzyOnDroid; both are to follow later.

What may come next is in [docs/ROADMAP.md](docs/ROADMAP.md). [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
says on one page how the app is put together, [docs/spec.md](docs/spec.md) has the whole design.

The user guide is on the website, <https://poctos.johanneskueber.com>.

## Requirements

Android 11 (API 30) or newer, with a screen lock set: the vault refuses to work without one. On Android 17 the app
asks for local network access before it connects to a machine on your LAN. Release builds refuse devices whose
Keystore is software only, which includes the Android emulator; use a debug build there. The demo cluster needs no
Talos cluster and no network.

## Build

The app takes [talos-kmp](https://github.com/johnnycube/talos-kmp), the Talos API client library, from Maven Central. On
Linux, with JDK 27 and the Android SDK:

```
./gradlew build                          tests, screenshot comparison, lint, debug and release APKs
./gradlew :app-android:assembleDebug     debug APK
```

[CONTRIBUTING.md](CONTRIBUTING.md) says how to build against a checkout of the library instead.
[docs/RELEASING.md](docs/RELEASING.md) has the release steps, and says how to check that a published APK was built from this
source.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) says how to build and test the app, how to send a change and which rules the code follows.

poctos was developed with the help of AI: Anthropic's Claude Fable and Claude Opus.

## Security

Report vulnerabilities privately, see [SECURITY.md](SECURITY.md).

## License

Copyright 2026 Johannes Küber. Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).

poctos is provided as is, without warranty. It is developed with the best intentions and with security in mind, but no guarantees
are given.

## Trademarks

Talos, Talos Linux and Sidero are trademarks of Sidero Labs, Inc. Kubernetes® is a registered trademark of The Linux
Foundation in the United States and/or other countries. They are used here only to say what poctos works with.
