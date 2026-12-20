<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and
  tools/check-release.py read only v*.md.
-->

## Changed

- New colours: greys without a tint, and petrol, the colour of poctos, for the main button, what is selected or switched on, the
  focus and progress. The signs and colours of a machine's state stay as they were. The logo and the app icon are petrol too.
- **Add cluster** is in one place on a screen: at the bottom on a phone, at the foot of the rail on a tablet, and as the button of
  a Home without clusters, where it read **Import a talosconfig**. That button stays in view while the text above it scrolls.
- Characters that poctos shows as a code, such as an invisible one in a name, are easier to read.
- **Every 30 s** is lighter while it is off, an empty box and its label, and nothing moves when you turn it on.
- The start screen is light on a light system, as the app is. It was always dark grey.
- **About** warns that poctos can reboot and shut down real machines, that you are responsible for what you do with it and that
  it comes without warranty. It also says that poctos is unofficial, not affiliated with or endorsed by Sidero Labs or the
  Kubernetes project.
- Only the machine that was rebooted or shut down ends that wait. Another machine with its name, or one that got its address
  meanwhile, no longer does.
- When the machine at that address gives another name, or none, poctos says after 10 minutes that yours may not be back, and
  stops checking.
- A reboot or shutdown confirmed after the write window had ended is in poctos's log too, as not sent.
- The question about a write with an unknown outcome is no longer hidden by a later one that was not sent.
- When a refresh of the member list fails, the screen says so under its title wherever the list stands, and the machines no longer
  look as if they had just answered: each says "Last answer: Ready", or what it was.
- A machine that does not answer says so once, with **Retry**. Before, each of its five to seven parts repeated the same sentence.
- A screen whose node cannot be reached, gives no answer in time or refuses the certificate says what to do, and names this phone's
  Wi-Fi or VPN. A row of the member list has a short form that fits a phone.
- When the first node of the talosconfig is down or faulty, poctos asks the next ones, and then the endpoint itself, for the list of
  machines.
  Before, the whole list failed although the other machines still answered.
- The progress of a write is titled **Reboot** or **Shutdown**, names the machine and the cluster, and says which action was refused
  or not sent.
- While a machine restarts or shuts down, the progress says that no answer is expected, instead of "Out of reach".
- The sheet for a control plane node says what must not happen meanwhile: that no other control plane node may fail.
- The line above **Open write window** says that the window closes at once when you leave poctos.
- The last write to a machine says how long ago it was, also in the sheet that asks about an unknown outcome.
- The import says where to run the command for a read-only certificate, and what to do when `talosctl` asks for a node. On a phone
  the command no longer breaks between "--" and "roles".
- Where a certificate has expired, and where the import finds a cluster that is already there, poctos says how to remove the old one.
- The lock screen says "screen lock" for the PIN, pattern or password.
- On a phone a machine's services and etcd follow its status, above memory, storage and logs; **Reboot** and **Shut down** come last.
  Turning the device keeps the section you were reading.
- A line of the cluster's health that is about one machine opens that machine.
- The machines, a machine and its disks, mounts and network say under their title how old their answers are, from one minute on.
- The sign of an unknown outcome grows with the font size, as the other signs do.
- Turning the device while you type the name of the machine keeps the keyboard open and the cursor where it was.
- A paused log keeps its place when poctos locks. The line a screen reader or the keyboard is on stays when the log is full.
- The QR scanner has a **Close** button, and after 15 seconds without a code it says what helps.

## Fixed

- **Every 30 s** lets a refresh end that takes longer than 30 seconds, as with three control plane nodes that do not answer. It
  began anew each time, so the screen kept the answer from before the outage.
- What the screens of a removed cluster showed goes from memory with the cluster. It stayed until poctos was closed.
- When the client key of one cluster is missing from the vault or damaged, its screens say so and what to do: remove the cluster
  and import its talosconfig again. Before, they named an unexpected failure.
- A machine without an address and with an empty or unusual hostname, or a talosconfig with two nodes in one entry
  (`nodes: ["10.0.0.2,10.0.0.3"]`), closed the app. Such a machine now stays in the list and says that it has no name poctos can
  ask, and the import names such an entry and what to write instead. A cluster imported with one opens and says so.
- A cluster removed while something still asked its machines could leave its client key in memory until poctos was closed.
- A machine in the list under an unusual id, or a load average that is no number, closed the app.
