<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Fixed

- On a phone held sideways you see the filter of a log whole while you type in it. Before, the on-screen keyboard covered its lower edge, and
  **Follow**, **Wrap**, **Copy** and every line lay under the keyboard. Now the title and the line count make room while the keyboard is open:
  the filter stands at the top with the three beside it, or above them where the log is narrow, and what still fits of the log shows its newest line.
  At the largest font sizes no whole line fits beside the filter: swipe up in the log, and the filter makes room too. On a narrow phone with
  the largest text the buttons under the filter are partly under the keyboard.
- About, the settings, the licences and their texts, the import, Home without a cluster, the lock screen, and a machine with its
  disks, network and mounts scroll wherever you swipe. Before, a swipe on the empty part beside the text did nothing, on a
  tablet and on a phone held sideways.
- On a tablet the list of machines ends above the on-screen keyboard while you type a hostname to reboot or shut down the machine
  beside it. Before, the last machines lay under it, however far you scrolled.
