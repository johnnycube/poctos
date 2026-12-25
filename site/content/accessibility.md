---
title: Accessibility
description: What poctos and this website are built for, what is known not to work yet, and how to report a problem.
---

This page says what the app and this website are built for, what is known not to work, what has not been checked,
and where to report a problem. It claims no conformance level.

## The app

This is about poctos {{< version >}}.

### Built for

- **Status is never shown by colour alone.** Each of the six states, Ready, Progressing, Warning, Failed, Suspended
  and Unknown, has its own shape, and text stands beside it: the word of the state, or what the machine reports.
- **Themes.** The app follows the light or dark setting of Android.
- **Font size.** All text follows the font size you set in Android, and icons grow with it. At a large size the dock at
  the bottom, the breadcrumb and the cluster tiles of the rail get higher, and names in them take a second line; in
  the dock the machine then stands below the cluster where the two do not fit side by side. Text from a machine that is
  longer than its place ends with **Show all**, and the hostname you type to confirm a write is always shown whole.
- **Screen readers.** A status badge announces the word of its state, also when it shows what the machine reports.
  Loading indicators have a description. On a tablet, the headers of the member table are announced as headings
  with the way the list is sorted. On a phone and a tablet each machine is read once, as one sentence, hostname and status first. In
  the demo cluster the line that says so is read before the title of the screen. A service that
  is not healthy is read with the word for its state. Sizes, speeds, times and ages are read in words, as
  "3.2 gibibytes" or "9 minutes 41 seconds left". The filter of a log says its name also while it holds text, and
  **Show all** says what it belongs to and whether it is open. When the first load of a screen fails, or a log does
  not open, that is said. While a sheet or a question is open, what lies behind, beside and below it is not read.
- **Keyboard.** In the member table Tab goes through the headers into the rows, and the arrow keys move from row to
  row and stop at the ends; Tab goes on from the list to the machine beside it.
- **The place is kept.** A screen that opens gets the focus on its title, Back returns it to the row you came from, and
  turning the device or unlocking keeps it, with a keyboard and with a screen reader. A sheet is read from its title.
- **Keyboard focus.** The focused control has a ring of 2 dp in petrol, 4 dp outside the control.
- **Selection.** The open machine in the list on a tablet has a 3 dp petrol bar at its start besides its tint, and
  "Every 30 s" shows an empty box while it is off and a check while it is on.
- **Touch targets.** The design system sets 48 dp as the smallest touch target. The lines of a log are lower by
  default; **Settings > Rows and keys > Large** makes each of them at least 48 dp high. See [Settings](/docs/settings/).
- **Time to read.** The message after copying a log goes by itself after 10 seconds. It stays longer if you choose so in
  Android under **Accessibility**, **Time to take action**. The time limits that protect something do not follow that
  setting: the 10 minutes of the write window, the app lock and the 60 seconds after which a copy leaves the clipboard.
- **A match of a log's filter** is set in semibold besides its tint.
- **Reduced motion.** With animations turned off in Android, the activity bar and the spinner stand still and stay
  visible.
- **Typeface.** Text is set in Atkinson Hyperlegible Next, addresses, logs and other values in JetBrains Mono.

### Known not to work yet

- **Small touch targets.** With **Rows and keys** on Compact, which is the default, a line of a log, which can be tapped to
  open it, is about 20 dp high at the normal font size. That is on purpose: a log is read as a page of many lines, and at
  48 dp a phone shows about a dozen of them. With **Large** each line is at least 48 dp high. Every line is a button of its
  own for a screen reader, and with a keyboard the arrow keys go from line to line.
- **Names in the dock and the rail** take two lines at most, also at a large font size, so a very long one ends in an
  ellipsis there. The rail stands at the side of a tablet and of a phone held sideways with large text. A screen reader
  says the whole name, and the title of the machine shows it.

### Checked, and not checked yet

- A walk through the app with TalkBack, large fonts, split screen and rotation was done on emulators of a phone and a
  tablet. What it found is repaired; the repairs were checked by automated tests only, but for two that TalkBack
  read on the emulator of a phone: the line of the demo cluster, and the list of machines.
- TalkBack has not been tried on a real phone or tablet.
- A signed release has run on one real phone, and 0.8.1 on a real tablet, by the maintainer.

## This website

### Built for

- **Keyboard.** Everything can be reached with the Tab key, in the order of the page, forwards and backwards. The
  focused element has an outline of at least 3:1 against what is around it, is not covered by the bar on top, and
  the outline stays in forced-colours mode.
- **Contrast.** Text has at least 4.5:1 against its background in the light and in the dark theme, large text at
  least 3:1. The site's build check measures this on every page when a browser is available.
- **Small screens and large text.** No page scrolls sideways at a width of 320 px, and none does at 200 % text
  size on a tablet or a desktop. Code blocks and the row of screenshots scroll inside themselves and can be reached
  with the keyboard.
- **Without JavaScript** every page can be read, and the footer links to every part of the site.
- **Images.** Screenshots have a text alternative. Status marks on the home page are a glyph with a word.
- **Links that open a new tab** say so to a screen reader. In the text they are also marked with an arrow.
- **Reduced motion** is respected.

### Known not to work yet

- The site has not been tested with a screen reader, and not on real phones or tablets. The checks so far are
  automated ones in Chromium and a walk through the pages with the keyboard.
- Without JavaScript the menu button on small screens, the search and the theme switch do nothing, and the site
  shows its light theme.
- Screenshots are pictures of the app. The text inside them does not grow with the text size; the text alternative
  and the caption say what they show.
- On a phone with the text size doubled, some pages of the guide scroll sideways: parts of them, such as the link
  to the next page, are wider than the screen. The home page does not.
{{% source-public %}}
- The GitHub icon in the bar on top opens a new tab and shows no arrow. A screen reader is told.
{{% /source-public %}}

## Report a problem

Use the contact on the [imprint page](https://johanneskueber.com/imprint/). Say what you tried, what happened, and
which device, Android version and assistive technology you use.

{{% source-public %}}
You can also open an issue in the project's repository:
[github.com/johnnycube/poctos/issues](https://github.com/johnnycube/poctos/issues).
{{% /source-public %}}
