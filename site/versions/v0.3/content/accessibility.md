---
title: Accessibility
description: What poctos and this website are built for, what is known not to work yet, and how to report a problem.
---

This page says what the app and this website are built for, what is known not to work, what has not been checked,
and where to report a problem. It claims no conformance level: the full accessibility pass of the app is still open.

## The app

This is about poctos {{< version >}}.

### Built for

- **Status is never shown by colour alone.** Each of the six states, Ready, Progressing, Warning, Failed, Suspended
  and Unknown, has its own shape, and text stands beside it: the word of the state, or what the machine reports.
- **Themes.** The app follows the light or dark setting of Android.
- **Font size.** All text follows the font size you set in Android. Some parts around it do not grow yet; see below.
- **Screen readers.** A status badge announces the word of its state, also when it shows what the machine reports.
  Loading indicators have a description. On a tablet, the headers of the member table are announced as headings
  with the way the list is sorted, and each row is read as one sentence, hostname and status first.
- **Keyboard.** In the member table Tab goes through the headers into the rows, and the arrow keys move from row to
  row and stop at the ends; Tab goes on from the list to the machine beside it.
- **Keyboard focus.** The focused control has a ring of 2 dp in the ink colour, 4 dp outside the control.
- **Selection.** The open machine in the list on a tablet has a 3 dp ink bar at its start besides its tint, and the
  switched-on chip "Every 30 s" shows a check besides its fill.
- **Touch targets.** The design system sets 48 dp as the smallest touch target.
- **Reduced motion.** With animations turned off in Android, the activity bar and the spinner stand still and stay
  visible.
- **Typeface.** Atkinson Hyperlegible Next and Mono keep `0` and `O`, and `1`, `l` and `I`, apart.

### Known not to work yet

These are known from reading the code and from measuring the colours. Contrast is given as measured; the target is
3:1 for the parts of a control. Repairs are planned. No version is set for them; the [Roadmap](/docs/roadmap/)
lists the full accessibility pass for 1.0.

- **The question before a cluster is removed is not closed off for a screen reader.** It is drawn over Home, but
  TalkBack can still reach what lies behind it.
- **Fixed heights.** The chips, the dock at the bottom, the breadcrumb and, on a tablet, the cluster tiles of the
  rail (56 dp) have a fixed height. They do not grow with the font size, so large text can be cut off.
- **Services of a machine.** The glyph of a service has no text for a screen reader. The row reads the state that
  Talos reports, for example `Running`, and not the word of the app's own verdict.
- **Borders.** The border of chips and outlined buttons has 1.3:1 to 1.7:1 against its background.

### Not checked yet

- No walk-through with TalkBack has been done yet, neither on a phone nor on a tablet.
- Large font sizes, split screen and rotation have not been checked through all core flows.
- The release build of 0.1.0 has only been used on one phone; the check of a release on a phone,
  step by step, has not been run yet.

The first two are part of the accessibility, large font and tablet pass that is planned for 1.0; see the
[Roadmap](/docs/roadmap/).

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
