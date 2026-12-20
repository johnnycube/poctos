<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Changed

- The import refuses an endpoint that no host can have, such as `cp..lab`, `::::` or `10.0.0.256`, and an IPv4 address in a short or
  old form, such as `10.1` or `010.0.0.1`, which the system may read as another address than is written. The same goes for a name with a broken `xn--` part, such as
  `xn--127-.0.0.1`, which was dialled as 127.0.0.1. It shows the entry, as for
  other wrong ones. Write the address in full, `10.0.0.1`.
- A cluster you imported earlier with such an endpoint goes on through its other endpoints, and poctos no longer tries the
  wrong one; a warning above its machines names it. If no other is left, its screens say so and name the first. Import a corrected talosconfig, then remove the old cluster.

- **About** and the introduction of the licences say that poctos is provided as is: developed with the best intentions and
  with security in mind, but without guarantees.
- **Licences** has a row for libyuv, which is part of the camera library, with its BSD licence, and the row of SQLCipher says that it
  contains database code of Android, under the Apache License 2.0. Both were missing.
