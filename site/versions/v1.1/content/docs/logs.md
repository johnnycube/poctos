---
title: Logs
description: Follow the log of a Talos service or the kernel log of a machine in poctos, as talosctl logs and talosctl dmesg do, and filter or copy lines.
weight: 6
---

poctos follows the log of a system service, as `talosctl logs <service>` does, and the kernel log of a machine, as
`talosctl dmesg` does. Open a machine, then tap a service under **Services** for its log, or **Kernel log** under
**Logs** for the kernel's messages. On a tablet or a foldable the log opens beside the machine, and the row of the
open log is marked; tap another service to switch. Back returns to the machine.

{{< screenshot src="feature-logs/logs/compact-dark.png" alt="The log of kubelet on talos-worker-2, 10.20.0.22: 40 lines, a filter field, Follow and Wrap turned on, Copy, and kubelet's lines wrapped to the width of the phone" caption="Following kubelet's log on a phone" >}}

## Following and pausing

A log opens with its last 500 lines; the kernel log with what the kernel still holds. New lines appear at the bottom
as the node writes them, and the newest line stays in view while **Follow** is on.

- **Scroll back** to read older lines: following pauses at once. A button at the bottom counts the lines that came
  since; tap it, or scroll to the very end, to follow again.
- **Follow** in the toolbar does the same without a gesture, for a keyboard or a screen reader. A line that either of them is on
  pauses the log too, so it stays in place while you read it, even when poctos no longer keeps the lines around it.
- A paused log is where you left it after poctos was locked.
- **Wrap** breaks long lines where the log is narrow: on a phone, beside its machine on a foldable, and at a large
  font size. A wrapped line indents its continuation, so you can tell where the next line begins. Where the log is
  wide, a line keeps to one row and the log scrolls sideways as a whole; turn **Wrap** on to break them there too.
- **Tap a line** to read it whole or copy it. The lines are close together; **Large** under **Rows and keys** in the
  [settings](../settings/) makes each at least 48 dp high.

{{< screenshot src="feature-logs/logs-paused/compact-light.png" alt="The log of etcd, paused: Follow is off, a note that 1200 older lines are no longer kept, JSON lines, and a button at the bottom with 3 new lines" caption="Paused, with three new lines below" >}}

## Filter

Type in **Filter lines** to keep only the lines that contain the text, whatever their case; the matches are
highlighted. The count under the title says how many of the lines kept match, and a screen reader hears it when
you stop typing. The filter stays when you rotate or
resize the window, and after an unlock. When no line matches, the log says **No line matches**, with **Clear the filter**. A filter can
name a host or a secret, so poctos asks the keyboard not to learn what you type there, and not to correct it. That
is a request: what a keyboard does with it is its own choice, and it may still show suggestions while you type.

On a phone held sideways the on-screen keyboard leaves little height. While it is open, the title and the count make room for the
filter, the buttons and the end of the newest line. At the largest font sizes no whole line fits beside the filter: swipe up in the
log to move the filter away. On a narrow phone with the largest text the buttons under the filter are partly under the keyboard.

## Copy

At a large font size **Copy** moves next to the title, as an icon, and the kind of log leaves the line under the
title, so the log keeps its room.

**Copy** puts the lines shown on the clipboard, one per line: all lines, or the matching ones while a filter is on.
**Copy line** in a line's sheet copies that line. In the sheet you can also select part of the line, long-press and
drag, and copy that: the menu offers **Copy** and **Select all**, and the copy gets the same protection below. Control
characters, such as an escape, are left out of a copy, so a pasted line brings no escape sequence into a terminal; a
carriage return or a line break inside a line becomes a space, so the words on either side stay apart, and tabs stay. A
log holds a token or a password more often than it should, so poctos copies log lines as sensitive: Android does not
show them in the clipboard preview, and keyboards that honour the flag keep them out of their clipboard history. poctos
takes the copy off the clipboard after 60 seconds and when it locks, but only while the clipboard still holds that copy:
what you copied since, in poctos or in another app, stays. Android lets poctos look at the clipboard only while poctos
is in front, and poctos clears only its own copy, so a clear that falls due while you are away happens the moment you
return to poctos; a screen turned off while poctos's window has the focus, with no screen saver over it, clears it at
once. A keyboard's own clipboard history is out of its reach. A copy holds at most 200,000 characters; when the lines
shown are more, poctos copies the newest lines that fit and says how many, and that it clears them as above. That notice
stays about 10 seconds, or longer if you set **Time to take action** in Android's accessibility settings, and goes earlier
once the copy is off the clipboard, cleared or replaced, and when poctos locks.
Should Android refuse the lines as too large for its clipboard, poctos says that they could not be copied. See
[The clipboard](../app-lock/#the-clipboard).

## What poctos keeps

poctos keeps the newest 5,000 lines of a log, and at most 2 million characters, in memory only. A note at the top
says how many older lines it let go. Lines are never written to storage; when you close the log, poctos lets go of
them. Lines that came faster than poctos could take them are marked where they are missing, and so is a line longer
than 16 KiB, of which poctos keeps the beginning.

## When the log stops

poctos follows a log only while you look at it. A few seconds after you leave it or switch to another app, it stops;
when you come back, it follows again from the lines it kept and asks only for new ones, with the note "Followed
again" where lines may be missing. The same happens after the app locked and you unlock it. Rotating or resizing does
not reconnect.

While a log opens, only its activity indicator runs. A log the node does not write to stops it after a few seconds,
since Talos does not say when a stream has opened, and then shows **No lines yet**: new lines appear as the node
writes them. A log the node ended without
a line says **The log ended without lines**, with **Follow again**.

When the node ends the stream, or the connection breaks, the lines read so far stay, and a banner above them says why,
with **Follow again**. When the log cannot be opened at all, because the node cannot be reached, the certificate's
roles do not allow it, the endpoint does not speak TLS 1.3, or local network access is missing, the failure takes the
log's place, with **Retry** or **Grant access**. See [Troubleshooting](../troubleshooting/).

{{< screenshot src="feature-logs/logs-broke/compact-dark.png" alt="The log of kubelet with a banner: The connection to the node broke. The lines read so far stay. A button Follow again, and the lines below" caption="A stream that broke keeps its lines" >}}

## Text from the machine

Every line is drawn as plain text, never as markup or links. Invisible and control characters show as visible
markers, and right-to-left text cannot reorder the line around it. A row shows the first 2,000 characters of a line;
its sheet shows the whole line.
