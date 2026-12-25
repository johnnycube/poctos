---
title: About and licences in the app
description: "The About screen of the poctos app: its version, its links and what a tap on one sends, and the licences of the fonts, glyph sets and libraries inside."
linkTitle: About and licences
weight: 14
---

## The About screen

Open **About** at the foot of Home. It is there with clusters and without. Back, the arrow or Esc leaves it.

It shows the version of poctos you have installed, warns what poctos can do to your machines, says why poctos exists,
what its library talos-kmp is and who makes it, and ends with five links and **Licences**. The text is the same as on [About](/about/) on this website.

{{< screenshot src="feature-shell/about-page/compact-light.png" alt="The About screen on a phone: poctos with its version, the warning that it can reboot and shut down real machines, why it exists, the library, who makes it, five links with their addresses, and Licences" caption="About, scrolled out to its full length" >}}

### The links

A link opens in your browser, or in the app you let open such addresses. There are five, they are fixed in the app, and
each shows its whole address:

| Link | Address |
| --- | --- |
| Guide and website | `poctos.johanneskueber.com` |
| Privacy policy | `poctos.johanneskueber.com/privacy/` |
| Source code | `github.com/johnnycube/poctos` |
| The library | `github.com/johnnycube/talos-kmp` |
| About the author | `johanneskueber.com` |

poctos hands over the address and nothing else, and loads nothing itself. If the address could not be opened, for want
of a browser for one, the screen says so under the link.

To poctos the browser is like any other app. When it covers poctos, an open write window closes at once and poctos
locks after 60 seconds. In split screen, with the browser beside it, poctos stays on the screen: a write window stays
open until its time is up, and the 60 seconds do not start. Locking the phone locks poctos in both cases. A copied value
is cleared as described in [Lock and vault](../app-lock/).

## The licences

poctos is licensed under the Apache License 2.0, and its source is on
[GitHub](https://github.com/johnnycube/poctos). It is provided as is, without warranty. It carries fonts,
glyph sets and libraries of other authors. The app lists them all with their licences and shows each full text, without
a network.

### How to open them

Open **About** at the foot of Home, then **Licences** at its end. Back, the arrow or Esc leaves it. On a
phone and on a medium window the list and a text are shown one at a time. On a wide window, a tablet in landscape for
one, the list stays on the left and the text opens beside it; the row of the open text is marked. Tap another row and its
text replaces the first. The list keeps its place when a text closes, and a text opens at its top.

{{< screenshot src="feature-shell/licences-pane/expanded-dark.png" alt="The licence list on the left with Bouncy Castle marked, and the text of its MIT License on the right" caption="The list beside a text on a tablet" >}}

### What the list holds

- **This app**: poctos itself, with its notice.
- **Fonts**: Atkinson Hyperlegible Next for text, and JetBrains Mono Nerd Font Mono for code and values.
- **Glyph sets in the monospace font**: Nerd Fonts adds the icon sets of other projects, each under its own licence:
  Powerline, IEC Power Symbols, Seti-UI, Devicons, Octicons, Font Awesome and its extension, Material Design Icons,
  Weather Icons, Pomicons, Font Logos and Codicons.
- **Libraries**: the open-source libraries that are in the app, among them talos-kmp, Bouncy Castle, Wire and
  SQLCipher. Where a library brings a notice, it is shown with its licence. OkHttp carries the Public Suffix List, which is
  under the Mozilla Public License 2.0; that text is listed with it. libyuv, which is part of the camera library, has its own
  row.
- **Protocol definitions**: the Talos API definitions, under the Mozilla Public License 2.0.

Each row says the name, what the part is for, and its licence. A tap opens the full text. An entry with several texts,
such as the monospace font, shows them one after the other, each under its file name.

### Where the texts come from

Every text is a file inside the app. Nothing is loaded when you open one, and the app does not use the network for it.
The files are the ones the projects publish, unchanged. The list is checked at every build against the libraries the
release contains: the build fails when a library has no entry. If the list cannot be read, the screen says so and offers
**Retry**.

The text is wrapped to the width of your screen. Tables and titles keep their lines. Words and order are those of the
file.

## Large font and screen reader

At the largest font size About, the list and the texts wrap and scroll; nothing is cut off. On About a screen reader
reads the title of each part as a heading and each address as a link. In the licences it reads each group and each
file name as a heading, and a row as its name, what it is and its licence.

{{< screenshot src="feature-shell/licences-text/large-font-light.png" alt="The licence texts of the monospace font at twice the font size on a narrow phone: every line wraps between words" caption="Twice the font size on a 320 dp wide phone" >}}
