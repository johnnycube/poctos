---
title: Licences in the app
description: The fonts, glyph sets and libraries inside the poctos app, where to open their licences in the app, and where the texts come from.
weight: 11
---

poctos is licensed under the Apache License 2.0, and its source will be published once the main features are stable. It carries fonts, glyph sets and libraries of other authors.
The app lists them all with their licences and shows each full text, without a network.

## How to open it

Open **Licences** at the foot of Home. It is there with clusters and without. Back, the arrow or Esc leaves it. On a
phone and on a medium window the list and a text are shown one at a time. On a wide window, a tablet in landscape for
one, the list stays on the left and the text opens beside it; the row of the open text is marked. Tap another row and its
text replaces the first. The list keeps its place when a text closes, and a text opens at its top.

{{< screenshot src="feature-shell/licences-pane/expanded-dark.png" alt="The licence list on the left with Bouncy Castle marked, and the text of its MIT License on the right" caption="The list beside a text on a tablet" >}}

## What the list holds

- **This app**: poctos itself, with its notice.
- **Fonts**: Atkinson Hyperlegible Next for text, and JetBrains Mono Nerd Font Mono for code and values.
- **Glyph sets in the monospace font**: Nerd Fonts adds the icon sets of other projects, each under its own licence:
  Powerline, IEC Power Symbols, Seti-UI, Devicons, Octicons, Font Awesome and its extension, Material Design Icons,
  Weather Icons, Pomicons, Font Logos and Codicons.
- **Libraries**: the open-source libraries that are in the app, among them talos-kmp, Bouncy Castle, Wire and
  SQLCipher. Where a library brings a notice, it is shown with its licence. OkHttp carries the Public Suffix List, which is
  under the Mozilla Public License 2.0; that text is listed with it.
- **Protocol definitions**: the Talos API definitions, under the Mozilla Public License 2.0.

Each row says the name, what the part is for, and its licence. A tap opens the full text. An entry with several texts,
such as the monospace font, shows them one after the other, each under its file name.

## Where the texts come from

Every text is a file inside the app. Nothing is loaded when you open one, and the app does not use the network for it.
The files are the ones the projects publish, unchanged. The list is checked at every build against the libraries the
release contains: the build fails when a library has no entry. If the list cannot be read, the screen says so and offers
**Retry**.

The text is wrapped to the width of your screen. Tables and titles keep their lines. Words and order are those of the
file.

## Large font and screen reader

At the largest font size the rows and the texts wrap and scroll; nothing is cut off. A screen reader reads each group
and each file name as a heading, and a row as its name, what it is and its licence.

{{< screenshot src="feature-shell/licences-text/large-font-light.png" alt="The licence texts of the monospace font at twice the font size on a narrow phone: every line wraps between words" caption="Twice the font size on a 320 dp wide phone" >}}
