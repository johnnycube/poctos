<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- The threads that talk to a cluster no longer keep its address in their names, which a debugger or adb can read. One idle
  thread may still show the address of one cluster for minutes.
