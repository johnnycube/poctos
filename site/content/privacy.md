---
title: Privacy
description: "What poctos and this website collect: the app nothing about you, the website's server a shortened IP address, kept for 30 days."
---

## The app

poctos collects nothing about you and sends nothing to the project.

- There is no account, no analytics, no telemetry, no crash upload and no server of the project that the app talks
  to.
- The app connects only to the Talos machines of the talosconfigs you import.
- **About** has four links: this website, the source code of poctos and of its library on GitHub, and the author's
  website. Only when you tap one, poctos hands its address to your browser, or to another app that you let open
  such links, and nothing else. poctos itself loads nothing from it. The app that opens it may learn from Android that
  poctos opened the address, and the site you visit has its own policy.
- The app can see whether one other app is on your phone, pock8s, and who signed it. It can see no other app. Only
  when you tap **Open in pock8s**, it hands pock8s the address of the cluster's Kubernetes API and nothing else.

### What stays on your phone

- **Credentials** (the client certificate and its private key of each cluster) live in the encrypted vault on the
  device. They never leave it, except that the certificate is presented to your machines when poctos connects.
- **Cluster settings** live in an encrypted database on the device: each cluster's name, endpoints, nodes, CA and its
  fingerprint, the certificate's roles, expiry and key type, and the column and direction you sorted its member list
  by.
- **The log of your writes** is in the same database: which machine you rebooted or shut down, when, and what came of it. It
  stays when you remove the cluster, and goes when you reset the vault.
- **Machine data** (members, status, services, etcd) is held in memory while you look at it and is not written to
  disk.
- The talosconfig itself is not stored. A pasted talosconfig is cleared from the clipboard right after reading it. A
  scanned QR code is read from the camera picture on the phone; no picture is saved.
- Android backup and device transfer are off, so none of this goes into a cloud backup.

Removing a cluster deletes its settings and its credentials from the device. Uninstalling the app deletes
everything.

### Permissions

| Permission | Used for |
| --- | --- |
| Internet | Connecting to your Talos machines |
| Local network access (Android 17) | Reaching machines on your LAN; asked only when you tap **Grant access** |
| Network state | Seeing whether a VPN carries a LAN address |
| Camera | Scanning a talosconfig QR code; asked only when you choose that source. Pictures are read on the phone and never stored |
| Hide overlay windows | Hiding other apps' overlays while poctos is in front |
| Biometrics | Unlocking the app and the vault |

## Downloads

The APKs are hosted on GitHub Releases. When you download a release, or when Obtainium checks for updates, GitHub
serves the files under [GitHub's own privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).

## This website

- The server that delivers this site logs your IP address only in a shortened form: the last two of its four numbers are
  replaced by 0, so 203.0.113.44 is stored as 203.0.0.0. The log keeps it for 30 days. Nothing else about you is
  collected.
- It sets no cookies.
- It has no analytics, no tracking, no comments and no embedded content from other sites.
- Fonts, scripts, images and the search index are served from this site. Nothing is loaded from another server.
- Search runs in your browser. What you type is not sent anywhere.
- Your choice of light or dark theme is kept in your browser's local storage and is never sent to the server.

Links to other sites, such as GitHub, take you to sites with their own policies.
