<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Changed

- The encrypted database runs on SQLCipher 4.22.0 with SQLite 3.55.0, which fixes nine known faults in SQLite. Nothing
  poctos does with its database reaches them. The database file and its key stay the same.
