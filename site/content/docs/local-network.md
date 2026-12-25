---
title: Android 17 local network access
description: Why Android 17 asks for local network access before poctos reaches a Talos machine on your LAN, which addresses count as local, and how to allow it.
linkTitle: Local network (Android 17)
weight: 13
---

Android 17 asks apps for **local network access** before they may reach addresses on your LAN. Talos machines in a
homelab usually live there. Nothing changes on Android 16 and older, and poctos asks nothing there.

## What counts as local

A machine is on the local network when its endpoint is:

- a private address: `10.x`, `172.16.x` to `172.31.x`, `192.168.x`,
- a link-local address (`169.254.x`, `fe80::`), a CGNAT address (`100.64.x` to `100.127.x`), or an IPv6 unique
  local address (`fc00::/7`),
- a `.local` name, or a name that resolves to one of the addresses above.

An address that a VPN carries through a subnet route, for example a WireGuard or Tailscale route, is not gated, and
poctos does not ask for it.

## What you see

Without the permission, Android does not refuse the connection; it lets it time out, which would look like a dead
machine. poctos checks every endpoint before it connects, sends no request, and explains instead:

> poctos needs local network access to reach clusters on your LAN.

with a **Grant access** button. The system dialog appears only after you tap it. Android shows the permission under
**Nearby devices**, with wording about finding and connecting to nearby devices; that is the same permission.

- After a denial, the text says so and the button asks again.
- When Android no longer asks, the button reads **Open settings** and opens the app's settings page, where you allow
  it under Nearby devices. poctos checks again when you come back.

Once access is granted, the screens load again by themselves.

{{< screenshot src="feature-machines/members-local-network/compact-dark.png" alt="Machines: poctos needs local network access to reach clusters on your LAN. 10.20.0.11 is on your local network. Grant access button" caption="Asked in place, before the first connection" >}}
