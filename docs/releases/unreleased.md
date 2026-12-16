<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Changed

- A machine gets one reboot or shutdown at a time. While an earlier one has not ended, poctos sends no second one, also from
  a second import of the cluster and after poctos was closed and started again. The machine's Actions say which write it
  waits for and for how long at most: 10 minutes after the machine took it.
- Of two control plane nodes confirmed at the same moment, the second is judged with the first one away.
- After a shutdown poctos says that a machine is probably off, not that it is, and looks on until 10 minutes have passed.
  Time in which poctos was locked or asleep no longer counts as time without an answer.
- A machine counts as back once it has been ready for 15 seconds without a break. Before, poctos could call it back when
  it was ready for a moment only.
- The question about a write with an unknown outcome is also asked when it was sent through another import of the
  cluster, and is no longer hidden by a write to another machine that had the address.
- The threads that talk to a cluster no longer keep its address in their names, which a debugger or adb can read. One idle
  thread may still show the address of one cluster for minutes.

## Fixed

- A write that was sent is no longer called "Not sent" when the phone's log was interrupted right after it.
