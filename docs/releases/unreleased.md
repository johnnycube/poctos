<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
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
- Only the machine that was rebooted or shut down ends that wait. Another machine with its name, or one that got its address
  meanwhile, no longer does.
- When the machine at that address gives another name, or none, poctos says after 10 minutes that yours may not be back, and
  stops checking.
- A reboot or shutdown confirmed after the write window had ended is in poctos's log too, as not sent.
- The question about a write with an unknown outcome is also asked when it was sent through another import of the
  cluster, and is no longer hidden by a write to another machine that had the address, or by a later one that was not sent.
- The focus follows one rule, with a keyboard and with TalkBack: a screen that opens gets it on its title, Back returns it to
  the row you came from, and turning the device or unlocking keeps it. TalkBack reads each pane of a tablet as a whole.
- A refresh no longer dims the answers on the screen. They stay readable, and open to a tap.
- TalkBack says when the health of the cluster changed, when a refresh got no answer, and when one you asked for is done. It
  no longer repeats that pock8s is not installed.
- The review of an import shows the CA fingerprint first, and each step starts at its top.
- A phone held sideways with large text shows one pane, and the title and the controls scroll away with the list, the machine
  or the log. Nothing lies under the camera hole any more.
- A machine opened again from the list starts at its top; Back still finds the place you left.
- An endpoint whose host has other characters than a name or an IP address can have is refused at the import. Write a name with
  letters such as "ä" in its `xn--` form.
- An answer that is larger than 32 MiB or that cannot be read is an error on the screen. It could end poctos before.
- The threads that talk to a cluster no longer keep its address in their names, which a debugger or adb can read. One idle
  thread may still show the address of one cluster for minutes.
- The lock screen keeps **Unlock** as its first button after every error and says what happened. **Reset vault** stands below it,
  and only where it can help.
- **Reset vault** deletes the whole database, so the log of the reboots and shutdowns goes too.

## Fixed

- A short error of the phone's key store or storage no longer makes poctos delete the cluster list or ask for a reset of the vault.
  Nothing is deleted unless the key is proven to be lost, and then Home says so.
- poctos no longer crashes at every start when its database is damaged, its key does not fit or an update cannot convert it. It
  says so and offers **Try again** and **Start over**.
- Opening a write window after the screen lock was removed and set again no longer makes the vault unreadable.
- An error of Android's key store while you unlock or open a write window is a message and no longer ends poctos.
- **Reset vault** finishes when the phone is turned meanwhile, and works when the database does not open.
- A write that was sent is no longer called "Not sent" when the phone's log was interrupted right after it.
- TalkBack says whether a context is ticked in the import, also when it is not, and the result of the log's filter.
- A log holds still while TalkBack is on one of its lines.
- TalkBack stays where it is while a followed log grows. After the app was unlocked by a typed PIN, every new line could
  take it back to the title.
- After an unlock the log's filter shows what the log is filtered by. Its cursor keeps its place when the device is turned, and
  the on-screen keyboard opens only where it was open before.
- After the device was turned or the app unlocked, TalkBack is on the row or control it was on, and no longer at the top of
  the screen.
- On a tablet TalkBack goes to a sheet that opens, and not to the pane beside it.
- TalkBack says when a refresh you asked for takes longer.
- TalkBack reads the time of the write window once and not every few seconds, and each step of a write by itself.
- Nothing beside a sheet is "Unlabelled" any more, and rows that open a screen are no switches.
- A few machines that do not answer no longer make the healthy ones look as if they did not answer either.
- **Every 30 s** lets a refresh end that takes longer than 30 seconds, as with three control plane nodes that do not answer. It
  began anew each time, so the screen kept the answer from before the outage.
- The speed of a network link is left out when its driver does not know it, as in a virtual machine.
- A long cluster name is shortened with one ellipsis. The sentence on the cluster's health wraps.
- The sort sheet stays open when a tablet is turned.
- After **Reset vault** no screen of a removed cluster stays open.
- What the screens of a removed cluster showed goes from memory with the cluster. It stayed until poctos was closed.
- The first key after a click shows the focus. `/` on the button that clears the log's filter goes to the filter.
- A sheet that opens while the on-screen keyboard is open no longer jumps in its first moment.
- On a phone held sideways the sheet of a write stands above the on-screen keyboard with the name, the field and the button.
- **Keep running** and the button of a write never change places, and neither do the two buttons of the question before a
  cluster is removed. A button that stops or removes something takes a tap only once it has stood still for a moment.
- TalkBack says when a machine stopped answering or is no longer ready although the cluster had a warning
  already, and the state of a service that is not healthy.
- When the client key of one cluster is missing from the vault or damaged, its screens say so and what to do: remove the cluster
  and import its talosconfig again. Before, they named an unexpected failure.
- The lock screen no longer keeps a processor busy while Android's prompt is open.
