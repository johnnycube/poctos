<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Added

- **Reboot and shut down.** A machine's new **Actions** reboot it or shut it down, one machine at a time and nothing
  more: no upgrade, no reset, no force, no power cycle. Each needs a write window for its cluster, which your
  fingerprint or screen lock opens for 10 minutes; going to the background, a lock or **Close write window** closes it
  sooner, and the cluster chip counts it down. Both need an `os:operator` or `os:admin` certificate; with `os:reader`
  nothing changes. Before the sheet and again right before the send, the machine is asked who it is, and an address
  that now answers as another machine gets no write. A reboot is confirmed by holding its button for a second, a
  shutdown by typing the hostname as shown, with its domain if it has one. A control plane node says what etcd keeps
  while it is away, and a write that would leave etcd without its quorum, or that takes the only control plane node
  away, is refused, with nothing to confirm. A control plane node poctos sent a reboot or shutdown in the last 15
  minutes counts as away until it is back (seen going away, then running, ready and with a healthy etcd), so a
  rolling reboot waits for each node; writes from `talosctl` or another phone are not seen. After the write poctos follows the machine until it is back, or off (or, when it never answered,
  may be off), and an answer that never came is shown as an unknown outcome, without a retry. Every write is recorded
  before and after the call in an action log in the encrypted database. Upgrading a machine is not in poctos: it
  waits for after 1.0 (the owner's decision of 8 December 2026); use `talosctl upgrade`. Under the hood there is one
  write authority: every write ticket names the window that minted it, and one write channel, built once with the
  app's one window, sends only tickets of that window, which checks the role and the confirmation from its own
  settings, never from the caller. Right before each endpoint is tried, the channel checks that the write is exactly
  the one you confirmed and goes to an endpoint of the cluster you confirmed, over a connection that trusts exactly its
  certificate authority; otherwise nothing is sent, and for
  another server poctos tells you: "The write would have gone to another server than the one you confirmed. Open
  the cluster and confirm again." A lock or a closed window while the library waits for the next endpoint stops the
  write too, and so does a confirmation that ran out: poctos says "Not sent: the app locked or went to the background,
  the write window closed, or the confirmation ran out before it went out. Nothing was sent." A lock while a write's
  secure connection to the machine is being set up (the TLS handshake) is "not sent" too, not an unknown outcome;
  while the machine has not yet answered the connection itself, the answer may come too late and show as unknown.
  Only that channel's code can send a write at all: the build gives talos-kmp's write
  API to no other part of the app, and tests compile the forgeries reviews found and check that the compiler refuses
  each one. If you registered a cluster twice, say read-only and admin, a write asks for the strictest confirmation of
  either registration. See Writes and "Read-only and admin registrations" in the guide.
- **Logs.** Tap a service on a machine to follow its log, or **Kernel log** for the kernel's messages, as
  `talosctl logs` and `talosctl dmesg` show them. The viewer works as pock8s's: new lines at the bottom while
  **Follow** is on, scroll back to pause, a button with the count of new lines to follow again, a filter that
  highlights its matches, **Wrap**, and a tap on a line to read it whole. On a tablet or a foldable the log opens
  beside its machine. poctos keeps the newest 5,000 lines in memory only and follows only while the log is shown;
  coming back or unlocking follows again and marks where lines may be missing. **Copy** puts the lines shown on the
  clipboard as sensitive, hidden from the clipboard preview and keyboards, and poctos takes them off the clipboard
  after a minute and when it locks, unless something else was copied since. In a line's sheet you can also select
  part of the line and copy it, with the same protection. See Logs in the guide.
- **Disks, mounts and network.** A machine's new section **Storage and network** opens its disks, its mounts and its
  network links and addresses, each on its own screen and beside the machine on a tablet, as `talosctl get disks`,
  `talosctl get mountstatus`, `talosctl get links` and `talosctl get addresses` show them. A link's state is told by
  glyph and word, its hardware type in words; a link that is down is a warning on a physical port or when it carries
  an address, while the tunnels every node keeps down, such as `tunl0`, are not. Each list shows its first 500 items
  and says how many more there are. A machine whose Talos version lacks one of them says so in its place.
  All of it works with an `os:reader` talosconfig. See A machine in the guide.
- **Cluster health.** The member list says above its machines how the cluster is: how many machines are ready and how
  many etcd members are healthy, and a finding for each machine that is not ready or cannot be reached, each etcd
  member that is not healthy or has had no leader for 10 seconds or more, a voting etcd member that discovery does not
  show, a lost quorum, and each part the certificate may not ask. The quorum is judged from the voting members the
  phone can reach: one that follows a leader shows it stands, it is lost only when none of them has had a leader for
  10 seconds (with some control plane nodes out of reach, it says that the members it can reach have no leader), and
  when no voting member answers it says the quorum cannot be judged. poctos computes it from what it reads anyway and
  asks every control plane node for its etcd status; a node that does not answer holds nothing back. See Members in the guide.
- **Certificate warnings.** From 30 days before the client certificate of a talosconfig ends, and from 90 days before
  its CA ends, Home and the member list warn with the date; once it has ended they show a failure with the date. Before, Home said only that
  the client certificate had expired.
- **Version skew.** When the machines run different Talos versions, the member list says which, and on how many
  machines.
- **Licences in the app.** **Licences** at the foot of Home lists poctos, its fonts and their glyph sets, the libraries and the Talos protocol definitions, each with its licence, and shows the full
  text of each, with the notices of poctos and talos-kmp. The texts are part of the app; nothing is loaded from the network.
  On a tablet the text opens beside the list. The build checks the list against the libraries of the release, so a
  library cannot ship without an entry. See "Licences in the app" in the guide.

## Fixed

- **Selected text stays in poctos.** The menu of selected text, such as the `talosctl` command or the CA fingerprint
  when you add a cluster, offered Translate and other apps that process text, and Android's smart selection sent
  long-pressed text to the system's text classifier. poctos 0.1.x and earlier did both, which handed the text to
  another app, without the sensitive flag. The menu now offers **Copy** and **Select all**, in a text field also
  **Cut** and **Paste**, and smart selection is off.


## Changed

- **Copies leave out terminal control codes.** A log line can hold escape sequences that colour, retitle or hide
  text, and a carriage return that lets the rest of a line overwrite its start. Every copy, from a Copy button or of
  text you select, leaves out the control characters other than tabs and line breaks; a carriage return on its own
  becomes a space.
- **TLS 1.3 only.** poctos offers TLS 1.3 and nothing older, as Talos speaks it. An endpoint that answers only in
  TLS 1.2 or older is not a Talos node but something in between: a proxy or load balancer that ends TLS, a firewall
  that inspects TLS, as some company and hotel networks have, or another service on that address. poctos refuses it,
  as 0.1.1 did, and now says so: "The endpoint does not speak TLS 1.3, which every Talos node speaks, so something
  other than the node answers there …". poctos 0.1.1 showed it as unreachable, and 0.1.0 still spoke TLS 1.2 with a
  server whose certificate the cluster CA signed. The failure is shown as failed, not as "cannot be reached", because
  asking again fails the same way until the endpoint or the network changes; **Every 30 s** stops asking a machine
  when every endpoint answers this way, and the screen says it is paused. With several endpoints poctos tries the
  next one first. See Troubleshooting in the guide.
- **Every 30 s keeps asking.** The member list stopped asking after any failure of its list, so a cluster whose
  first node rebooted stayed stale until a refresh by hand. Now every screen keeps asking through a node that cannot
  be reached or does not answer in time, and pauses only on what asking again does not fix: no endpoint that speaks
  TLS 1.3, or a client certificate the node refuses, for example because it expired. See Refresh in the guide.
- **The member table's header stays at the top** while the rows scroll.
