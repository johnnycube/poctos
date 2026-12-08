<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Added

- **Logs.** Tap a service on a machine to follow its log, or **Kernel log** for the kernel's messages, as
  `talosctl logs` and `talosctl dmesg` show them. The viewer works as pock8s's: new lines at the bottom while
  **Follow** is on, scroll back to pause, a button with the count of new lines to follow again, a filter that
  highlights its matches, **Wrap**, and a tap on a line to read it whole. On a tablet or a foldable the log opens
  beside its machine. poctos keeps the newest 5,000 lines in memory only and follows only while the log is shown;
  coming back or unlocking follows again and marks where lines may be missing. **Copy** puts the lines shown on the
  clipboard as sensitive, hidden from the clipboard preview and keyboards, and poctos takes them off the clipboard
  after a minute and when it locks, unless something else was copied since. See Logs in the
  guide.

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
