<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Changed

- The encrypted database runs on SQLCipher 4.22.0 with SQLite 3.55.0, which fixes nine known faults in SQLite. Nothing
  poctos does with its database reaches them. The database file and its key stay the same.
- **Open in pock8s** accepts a pock8s from Google Play too, not only the one from GitHub. poctos 1.1.0 and older say of it that it is not signed
  by its developer.
- The installation guide names the certificates of poctos on Google Play and says how to check an install from there.
