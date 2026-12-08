---
title: Licences in the app
weight: 9
---

poctos is open source under the Apache License 2.0, and it carries fonts, glyph sets and libraries of other authors.
The app lists them all with their licences and shows each full text, without a network.

## How to open it

Open **Licences** at the foot of Home. It is there with clusters and without. Back, the arrow or Esc leaves it. On a
phone and on a medium window the list and a text are shown one at a time. On a wide window, a tablet in landscape for
one, the list stays on the left and the text opens beside it; the row of the open text is marked with a bar. The list
keeps its place when a text closes, and a text opens at its top.

{{< screenshot src="feature-shell/licences-two-pane/expanded-dark.png" alt="The licence list on the left with Bouncy Castle marked, and the text of its MIT License on the right" caption="The list beside a text on a tablet" >}}

## What the list holds

- **This app**: poctos itself, with its notice.
- **Fonts**: Atkinson Hyperlegible Next for text, and JetBrains Mono Nerd Font Mono for code and values.
- **Glyph sets in the monospace font**: Nerd Fonts adds the icon sets of other projects, each under its own licence:
  Powerline, IEC Power Symbols, Seti-UI, Devicons, Octicons, Font Awesome and its extension, Material Design Icons,
  Weather Icons, Pomicons, Font Logos and Codicons.
- **Libraries**: the open-source libraries that are in the app, among them Bouncy Castle, Wire, SQLCipher and
  talos-kmp.
- **Protocol definitions**: the Talos API definitions, under the Mozilla Public License 2.0.

Each row says the name, what the part is for, and its licence. A tap opens the full text. An entry with several texts,
such as the monospace font, shows them one after the other, each under its file name.

## Where the texts come from

Every text is a file inside the app. Nothing is loaded when you open one, and the app has no network access for it.
The files are the ones the projects publish, unchanged. The list is checked at every build against the libraries the
release contains, so a library cannot ship without an entry. If the list cannot be read, the screen says so and offers
**Retry**.

The text is wrapped to the width of your screen. Tables and titles keep their lines. Words and order are those of the
file.

## Large font and screen reader

At the largest font size the rows and the texts wrap and scroll; nothing is cut off. A screen reader reads each group
and each file name as a heading, and a row as its name, what it is and its licence.
