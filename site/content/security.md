---
title: Security
description: The security model of poctos and how to report a vulnerability.
toc: true
---

poctos holds Talos client certificates and their private keys on a phone, and decides which CA to trust for a
cluster. A Talos key with an admin role can reset or wipe machines, so this page says what poctos does to keep a lost or
borrowed phone from giving access to a cluster, and where that ends. What is listed here is on from the first launch; you
do not have to turn anything on. The model is
pock8s's, minus what does not apply to a Talos browser.

## Read-only but for two writes

- poctos has two write calls of the Talos API, reboot and shutdown of one machine, and no other. Each needs a
  certificate whose role allows it, a write window that your fingerprint or screen lock opens, and a confirmation
  that names the machine ([Writes](/docs/writes/)). With an `os:reader` certificate poctos offers neither, and Talos refuses
  both.
- The import recommends a certificate with the `os:reader` role, which is all poctos needs to read: it can read the
  state and the logs of the machines, but Talos lets it change nothing and read no secret resources. A log can still hold a
  secret that a service wrote into it. Certificates with more rights (such as `os:operator` or `os:admin`),
  or with a role poctos does not know, are imported only after a visible warning, and their role stays visible on Home and
  in the cluster chip. See [Create a read-only talosconfig](/docs/add-cluster/#create-a-read-only-talosconfig).

## Server trust

- Every connection is mutual TLS to apid, on port 50000 unless the talosconfig names another (443 for an endpoint
  written as `https://talos.example`, as with `talosctl`): poctos authenticates with the client certificate of the
  talosconfig, and the machine with its server certificate, which must name the address poctos connects to.
- poctos follows the phone's proxy: a Wi-Fi proxy, a proxy configuration file, or a SOCKS proxy Android names, as
  `talosctl` follows `HTTPS_PROXY`. Through an HTTP proxy poctos asks for a tunnel to the endpoint's host and port, so
  the proxy learns which endpoint you connect to and when, and nothing else: the mutual TLS runs through the tunnel to
  the machine, the proxy cannot read it, and a change breaks the connection. A proxy that asks for a password or
  refuses the tunnel leaves the cluster out of reach; poctos sends it nothing more.
- A talosconfig that signs in through Omni, with keys of a browser login and Omni's web certificate, is refused at the
  import: it would need a second way to trust a server.
- The CA of the talosconfig is the only trust anchor for its cluster. System CAs and CAs installed by you or a device
  administrator are never trusted for a cluster, there is no trust on first use and no "continue anyway".
- Before the import, the review shows the full SHA-256 fingerprint of the CA, so you can compare it.
- Plain http is refused by the app's network security configuration.

## Credentials

- The client certificate and its key live only in the vault: never in the database, never in logs, never in the app's
  saved state. A talosconfig is never stored as a whole; it is read once into memory, the clipboard is cleared after a
  paste, and the import forgets it when the app locks. A picked file is read only while the app is unlocked, and a
  lock during the read drops it; its bytes are overwritten once decoded.
- A QR code of a talosconfig is the private key on a screen. poctos reads it on the phone and stores no picture: no
  photo, no video, no file, no log, and its copy of each camera frame, and the decoder's byte copies of the code, are
  wiped after decoding (some of the decoder's working copies, and the text itself, wait for Java's garbage collector).
  The scanner is not open to other apps, blanks itself in screenshots and in the recent apps, closes when you
  leave poctos, the screen turns off or the app locks, and hands the text to the import only while the app is
  unlocked. The risk is the screen that shows the code: put only a read-only key in one, never
  show it where others or a camera can see it, and close it right after the scan. See
  [Scan a QR code](/docs/add-cluster/#scan-a-qr-code).
- The vault is encrypted with AES-256-GCM. Its key sits in the Android Keystore, in StrongBox when the phone has it,
  and can only be used after you authenticate with strong biometrics or the device credential, for every unlock.
- Talos up to 1.14 issues Ed25519 client keys, which the Android Keystore cannot hold or use for this connection on the
  Android versions poctos supports. Clusters made with Talos 1.15, or whose CA was rotated with it, get ECDSA keys;
  poctos stores every key the same way.
  The private key is therefore stored as PEM text inside its vault entry, sealed with the
  vault's key, and decrypted only when a connection is built. An attacker who runs code inside the unlocked app could
  read it from memory; with a read-only key that gives read access only. The Android Keystore offers Ed25519 only
  from Android 13 and only where the phone supports it, and the Talos client library cannot sign the connection with
  a Keystore-held Ed25519 key. The decision is revisited when poctos needs Android 13 and the library can. See also
  [Read-only and admin registrations](/docs/registrations/): a second registration of the cluster with an `os:reader`
  key keeps everyday browsing on a key that cannot write.
- Release builds refuse a Keystore that lives in software only.
- The local database is encrypted with SQLCipher. It holds what describes a cluster (name, endpoints, nodes, CA, roles,
  certificate expiry and key type), how you sorted its lists, and the log of the reboots and shutdowns you sent. No key of a
  cluster. The app's [settings](/docs/settings/) are outside of both, in a small file that is not encrypted and says nothing about
  a cluster.
- An error of the Keystore or the storage deletes nothing. Only a key that is proven to be lost makes poctos replace its
  database, and the vault goes only when you reset it.
- Android backup and device transfer are off for all app data.

## App lock

poctos starts locked and locks again after 60 seconds in the background, when the screen turns off and when the
device locks. On Android 14 and newer Android may pause poctos in the background; a lock that falls due then takes
effect when you return, before anything is shown if the phone slept or the 60 seconds passed. Locking cancels
every read that is running, so nothing it answers is shown; a write already on its way goes on. It then closes the client
of every cluster, which lets go of the decrypted client keys, and wipes the vault's key material. No request starts
until you unlock.
Details: [Lock and vault](/docs/app-lock/).

## On the screen

- Every window sets `FLAG_SECURE`: screenshots, screen recording, casting to insecure displays and the preview in
  the recent apps are blocked.
- On Android 12 and newer, overlays of other apps are hidden while poctos is in front. A tap on the unlock button
  through another app's overlay is rejected.
- Text from a machine (hostnames, service messages, conditions, etcd alarms) is shown as text, never as markup or
  links, with a length cap. Invisible and direction-changing characters are made visible, so a name cannot use
  them to pass for another one. Letters that only look like others stay as they are.
- Copies of a log and text you select or copy out of a field are sensitive: on Android 13 and newer the clipboard
  preview hides them, and keyboards that honour the flag keep them out of their history. poctos clears them from the
  clipboard after 60 seconds and on lock if they are still there. Android lets poctos look at the clipboard only while
  poctos is in front, and poctos clears only its own copy, so a clear that falls due while you are away happens when
  you come back to poctos, also after poctos was ended. A screen turned off while poctos's own window has the focus,
  with no screen saver over it, clears the copy at once. A keyboard's own clipboard history is outside poctos's reach.
  Every copy leaves out terminal control codes, so pasting a log line into a terminal cannot run an escape sequence.
  The menu of selected text offers no other app (Translate and the like) and no smart selection, so selected text stays
  in poctos unless you copy it. See
  [The clipboard](/docs/app-lock/#the-clipboard).

## No backend

No account, no analytics, no telemetry, no crash upload, no relay server. The app talks only to the Talos machines
you import; a link of the About screen opens in your browser, or another app that you let open it, not in poctos. Release
builds strip the app's log calls. See the [privacy policy](/privacy/).

## Releases and supply chain

- Releases after 1.0.2 are built from their tag by a workflow on GitHub, and the maintainer signs that very APK on their own
  computer. The signing key is not on GitHub. Every release on GitHub is signed with the same key, which is not pock8s's;
  [check its fingerprint](/docs/install/#verify-the-apk) before you install.
- From 1.1.0 on poctos is on Google Play too. Google builds its APKs from the bundle of the same workflow run and signs them with keys that
  Google generated for poctos; the project's release key is never given to Google. [The install
  page](/docs/install/#verify-an-install-from-google-play) names their certificates. The upload key signs only what goes to Google, and
  no installed app carries it.
- Every dependency of the build, the Talos API client library included, is checked against pinned SHA-256 sums, and
  the CI actions are pinned by commit.
- The app's only exported component is its launcher activity. The QR scanner is an activity of its own that no other
  app can start.
- poctos talks to one other app, pock8s, and only when you tap **Open in pock8s**. It first checks who signed the
  installed pock8s: its developer or, for an install from Google Play, Google with its keys for pock8s. An app that only uses the name gets
  nothing. poctos 1.1.0 and older, and 1.1.1 on Android 16 and older, accept the pock8s from GitHub alone. What it sends is the address
  of the cluster's Kubernetes API, which the screen shows in full: no credential and no name. It asks for no answer and
  gets none. pock8s needs no permission to receive it, and checks the address again by its own rules. The address comes from a machine, so poctos accepts only a plain host name or IP address with a port, and
  none that points back at the phone.
- poctos opens web addresses, and only the five of the **About** screen: this website, its privacy policy, the source
  code of poctos and of talos-kmp on GitHub, and the author's website. They are fixed in the app and all https; nothing a machine or a
  talosconfig says can become one, and text from a machine is never a link. A tap hands the address to your browser, or to
  another app that you let open such links, and nothing else: no data of a cluster, no credential, no added referrer.
  Android itself can tell that app that poctos opened the address. poctos requests nothing from these sites itself and
  needs no permission for them. The lock, an open write window and a copied value behave as with any other app in front
  of poctos or beside it. See [About and licences](/docs/app-licences/#the-links).

## Report a vulnerability

Please report vulnerabilities privately, through the contact on the
[imprint page](https://johanneskueber.com/imprint/). Say in the first message that it is a security report and keep the
details to the reply.
{{% source-public %}}
You can also use GitHub's private vulnerability reporting: open the repository's
**Security** tab and choose **Report a vulnerability**
([github.com/johnnycube/poctos/security/advisories/new](https://github.com/johnnycube/poctos/security/advisories/new)).
The full policy is in
[SECURITY.md](https://github.com/johnnycube/poctos/blob/main/SECURITY.md).
{{% /source-public %}}

Do not open a public issue, pull request or discussion for a vulnerability.

A useful report contains:

- the app version or commit, the Android version and the device,
- what an attacker controls, for example a talosconfig, an apid response, another app on the device, or physical
  access to an unlocked or locked device,
- the impact, and steps or a test that reproduce it.

I answer as soon as I can. Fixes are developed in private and published once a fixed release is available. Reporters are
credited unless they prefer otherwise.

Problems in the Talos API client library, talos-kmp, belong to its own security policy{{% source-public %}}
([talos-kmp](https://github.com/johnnycube/talos-kmp)){{% /source-public %}}. If you are unsure where a problem lives, report it to poctos.

### Supported versions

Only the latest release receives security fixes. There are no long-term support branches.

### Scope

In scope: everything in the poctos repository, including the vault and app lock, the import of talosconfig files and
pasted text, the CA pinning and mutual TLS through talos-kmp, the handling of untrusted text from machines, the
release signing and the build's supply chain.

Out of scope: vulnerabilities in Android, Talos Linux or third-party dependencies themselves. Report those upstream,
but do tell the project if poctos uses a dependency in a way that makes it exploitable. Attacks that need root access
to the device or a debuggable build are out of scope too.

## Warranty

poctos is provided as is, without warranty. It is developed with the best intentions and with security in mind, but
no guarantees are given.
