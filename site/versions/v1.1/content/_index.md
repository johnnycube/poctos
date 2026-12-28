---
title: poctos
description: "A browser for Talos Linux clusters on Android: members, machine status, services, etcd, logs, disks and network. Reboot and shutdown behind a write window."

# The home page is laid out by layouts/home.html from these values. Strings are inline Markdown; {version} becomes
# the release these docs describe (versions/versions.json). Describe only what is built.

statement: poctos is a browser for Talos Linux clusters on Android.
lead: >-
  Version {version} reads Talos machines through their API (apid): members, status, services, etcd, logs, disks and
  network. It changes a machine only to reboot or shut it down, inside a write window you open.

hero:
  shot: feature-machines/members/compact
  ratio: "400/520"
  alt: >-
    Machines of a cluster on a phone: three control plane nodes and two workers, each with address, Talos version and
    its own status: Ready, a node that cannot be reached, Asking, and a warning that kubelet is not healthy
  caption: The machines of a cluster on a phone. Each one answers for itself; a failure stays in its row.

facts:
  - term: Runs on
    value: Android 11 and newer, phones and tablets
  - term: Needs
    value: "A talosconfig, as a file, pasted or from a QR code. A certificate with the `os:reader` role is enough"
  - term: Talks to
    value: Only the endpoints of the talosconfigs you import, on port 50000 unless an endpoint names another
  - term: Get it from
    value: GitHub Releases
  - term: Licence
    value: Apache License 2.0

audience: >-
  For people who run Talos Linux. When a node is in trouble, you want to see it from your phone without carrying a
  key that could wipe the cluster. poctos is the sibling of [pock8s](https://pock8s.johanneskueber.com), with the same
  security model and the same design: pock8s looks at Kubernetes, poctos looks at the Talos machines underneath.

rows:
  - state: works
    name: Read-only import
    text: >-
      A certificate with the `os:reader` role is all poctos needs to read, and the import recommends one. An admin
      talosconfig still imports, after a visible warning.
    link: docs/add-cluster/#create-a-read-only-talosconfig
    linkText: Add a cluster
  - state: works
    name: Members
    text: >-
      The machines from cluster discovery, as `talosctl get members` lists them, each asked for its own status.
    link: docs/members/
    linkText: Members
  - state: works
    name: A machine
    text: >-
      Its stage and unmet conditions, the Talos version, memory and load, its services with unhealthy ones on top,
      and etcd on control plane nodes.
    link: docs/machine/
    linkText: A machine
  - state: works
    name: Failures in place
    text: >-
      Each part of a screen is its own call. A node that cannot be reached, or a call your certificate may not make,
      shows its failure in its place; the other parts still show.
    link: docs/machine/
    linkText: A machine
  - state: works
    name: Refresh
    text: >-
      Pull down or tap the refresh button. "Every 30 s" lets an open screen ask again by itself; it is off until
      you turn it on.
    link: docs/refresh/
    linkText: Refresh
  - state: works
    name: Logs and dmesg
    text: >-
      Follow a service's log or the kernel log of a machine, as `talosctl logs -f` and `talosctl dmesg -f` show
      them: pause, filter, wrap. Lines stay in memory only.
    link: docs/logs/
    linkText: Logs
  - state: works
    name: Storage, network and health
    text: >-
      Disks, mounts, network links and addresses as `talosctl get` shows them. The cluster's health and etcd's
      quorum above the members, with warnings for certificates that run out and for mixed Talos versions.
    link: docs/machine/#storage-and-network
    linkText: A machine
  - state: works
    name: QR import
    text: >-
      Scan a read-only talosconfig from a QR code in your terminal. The camera is asked for only then, and no
      picture is stored.
    link: docs/add-cluster/#scan-a-qr-code
    linkText: Scan a QR code
  - state: works
    name: Reboot and shut down
    text: >-
      One machine at a time, with an `os:operator` or `os:admin` certificate, inside a 10-minute write window your
      fingerprint or screen lock opens, after a confirmation that names the machine. No upgrade or reset.
    link: docs/writes/
    linkText: Writes
  - state: works
    name: Demo cluster
    text: >-
      Six made-up machines inside the app, to look at poctos without a Talos cluster. No certificate, no network, and
      nothing is sent.
    link: docs/demo/
    linkText: Try the demo cluster
  - state: notyet
    name: Tried on many devices
    text: >-
      A signed release ran on one phone with Android 17, and 0.8.1 on a real tablet; most other checks ran on
      emulators. Not tried yet: a reboot sent from a phone to a real machine.
    link: docs/not-yet/#what-was-tested-and-how
    linkText: What was tested, and how
  - state: notyet
    name: Kubernetes view
    text: None. That is what [pock8s](https://pock8s.johanneskueber.com) is for; the member list opens it there.
    link: docs/not-yet/
    linkText: Not yet, in full
  - state: notyet
    name: F-Droid
    text: None. poctos is on GitHub Releases and on Google Play. F-Droid is to follow later.
    link: docs/roadmap/#where-to-get-it
    linkText: Where to get poctos

screens:
  intro: >-
    The layout follows the window, not the device: a dock at the bottom of a phone, a rail and two panes on a tablet.
    The pictures come from the app's screenshot tests, with made-up clusters.
  tablet:
    shot: feature-shell/home/expanded
    ratio: "1280/400"
    alt: >-
      Tablet layout: a rail on the left with the clusters basement, garage-admin and homelab, and the cluster list with
      the role of each certificate and its endpoints: basement can change machines, garage-admin can reset the cluster
      and its certificate has expired, homelab is read-only
    caption: >-
      Home on a tablet. Each cluster shows what its certificate could do and, where the app knows the date, when it
      expires.
  strip:
    - shot: feature-machines/machine-control-plane/compact
      alt: >-
        A control plane machine: Running and ready, version v1.14.7, memory 2.1 GiB of 4.0 GiB used and the load
        averages, nine running services, and etcd
      caption: A control plane machine
    - shot: feature-machines/machine-worker-trouble/compact
      alt: >-
        A worker with a warning, waiting for nodeReady; the memory part refused because the certificate's roles do
        not allow it; and a failed health check of kubelet on top of the services
      caption: Trouble on top, failures in place
    - shot: feature-clusters/add-source/compact
      alt: >-
        Add a Talos cluster: the advice to use a read-only certificate with the talosctl command, and the choices
        Open file, Paste from clipboard and Scan a QR code
      caption: Import a talosconfig
    - shot: feature-clusters/add-review-reader/compact
      alt: >-
        Review before import of a context with the role os:reader: Recommended, this certificate can only read;
        endpoints, nodes, the SHA-256 fingerprint of the CA, the certificate, its expiry and the Ed25519 key
      caption: Review before import
    - shot: feature-shell/home/compact
      alt: >-
        Clusters on Home: basement can change machines, garage-admin can reset the cluster and has an expired
        certificate, homelab is read-only
      caption: Home, with the role of each certificate

security:
  - term: Two writes
    text: >-
      Reboot and shutdown of one machine are the only write calls of the Talos API in the app. Each needs a
      write window your fingerprint or screen lock opens and a confirmation, and is checked again right before it
      leaves. A certificate with more rights than `os:reader` is imported only after a visible warning.
  - term: Server trust
    text: >-
      Every connection is mutual TLS to apid, on port 50000 unless the talosconfig names another. The CA of the
      talosconfig is the only trust anchor for its cluster: no system CAs, no trust on first use, no "continue
      anyway".
  - term: Credentials
    text: >-
      The client certificate and its key live only in a vault encrypted with AES-256-GCM. Its key sits in the Android
      Keystore and opens after strong biometrics or the device credential, for every unlock.
  - term: App lock
    text: >-
      poctos starts locked and locks again after 60 seconds in the background, when the screen turns off and when the
      device locks. Locking cancels every read that is running and closes the client of every cluster; a write
      already on its way goes on. No request starts until you unlock.
  - term: On the screen
    text: >-
      Every window sets `FLAG_SECURE`: screenshots, screen recording and the preview in the recent apps are blocked.
  - term: No backend
    text: No account, no analytics, no telemetry, no crash upload, no relay server.

install:
  needs: >-
    poctos needs Android 11 or newer, a screen lock, a Keystore in secure hardware, and network access from the phone
    to the Talos API of your machines (apid, port 50000 by default). Each release is one signed APK on
    GitHub. poctos is on Google Play too, signed by Google with other keys; these steps are for the APK.
  steps:
    - title: Download the APK
      text: >-
        Get `poctos-{version}.apk` from [GitHub Releases](https://github.com/johnnycube/poctos/releases).
        [Obtainium](https://github.com/ImranR98/Obtainium) can follow such a page. It installed an earlier release, 0.6.0, on a
        phone; an update through it is not on record yet.
    - title: Check the signature
      text: >-
        Every release on GitHub is signed with the same key, poctos's own. Run
        `apksigner verify --print-certs poctos-{version}.apk`; the line with `certificate SHA-256 digest:` must
        show this fingerprint.
      fingerprint: true
      after: >-
        An APK you downloaded that is signed with another key is not from this project. Do not install it. An install from Google Play has
        [other fingerprints](/docs/install/#verify-an-install-from-google-play).
    - title: Open it and add a cluster
      text: >-
        poctos starts locked: unlock it with your fingerprint, with face unlock where the phone rates it as strong,
        or with your screen lock. Then
        [add a cluster](/docs/add-cluster/).
---
