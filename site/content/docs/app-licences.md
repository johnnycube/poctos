---
title: Licences in the app
weight: 8
---

poctos is open source under the Apache License 2.0, and it carries fonts, glyph sets and libraries of other authors.
The app lists them all with their licences, and shows each full text, without a network.

Open **Licences** at the foot of Home. It is there with clusters and without. Back, the arrow or Esc leaves it.

## What the list holds

- **The app**: poctos itself.
- **Fonts**: Atkinson Hyperlegible Next for text, and JetBrains Mono Nerd Font Mono for code and values.
- **Glyph sets in the monospace font**: Nerd Fonts adds the icon sets of other projects, each under its own licence:
  Powerline, IEC Power Symbols, Seti-UI, Devicons, Octicons, Font Awesome and its extension, Material Design Icons,
  Weather Icons, Pomicons, Font Logos and Codicons.
- **Libraries**: the open-source libraries that are in the app, among them Bouncy Castle and Wire.
- **Protocol definitions**: the Talos API definitions, under the Mozilla Public License 2.0.

Each row says the name, the licence in a few words and what the part is for. A tap opens the full text of the licence.
An entry with several texts, such as the monospace font, shows them one after the other, each under its file name.

## Where the texts come from

Every text is a file inside the app. Nothing is loaded when you open them, and the app has no network access for it.
The files are the ones the projects publish, unchanged. The list is checked at every build against the libraries the
release contains, so a library cannot ship without an entry.

The text is wrapped to the width of your screen. Tables and titles keep their lines. Words and order are those of the
file.

At the largest font size the rows and the texts wrap and scroll; nothing is cut off. A screen reader reads each group
and each file name as a heading.
