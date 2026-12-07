<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- **TLS 1.3 only.** poctos offers TLS 1.3 and nothing older, as Talos speaks it. An endpoint that answers only in
  TLS 1.2 or older is not a Talos node but something in between: a proxy or load balancer that ends TLS, a firewall
  that inspects TLS, as some company and hotel networks have, or another service on that address. poctos refuses it,
  as 0.1.1 did, and now says so: "The endpoint does not speak TLS 1.3, which every Talos node speaks, so something
  other than the node answers there …". poctos 0.1.1 showed it as unreachable, and 0.1.0 still spoke TLS 1.2 with a
  server whose certificate the cluster CA signed. The failure is shown as failed, not as "cannot be reached", because
  asking again fails the same way until the endpoint or the network changes; **Every 30 s** stops asking a machine
  when every endpoint answers this way, and the screen says it is paused. With several endpoints poctos tries the
  next one first. See Troubleshooting in the guide.
