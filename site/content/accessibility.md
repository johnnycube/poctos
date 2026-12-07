---
title: Accessibility
description: What poctos and this website are built for, what is known not to work yet, and how to report a problem.
---

This page says what the app and this website are built for, what has not been checked or does not work yet, and
where to report a problem. It claims no conformance level: the full accessibility pass of the app is still open.

## The app

### Built for

- **Status is never shown by colour alone.** Each of the six states, Ready, Progressing, Warning, Failed, Suspended
  and Unknown, has its own shape and its word.
- **Themes.** The app has a dark, a true black and a light theme.
- **Font size.** Every text size follows the font size you set in Android.
- **Screen readers.** A status is announced by its word. Loading indicators have a description.
- **Touch targets.** The design system sets 48 dp as the smallest touch target.
- **Reduced motion.** With animations turned off in Android, the activity bar and the spinner stand still and stay
  visible.
- **Typeface.** Atkinson Hyperlegible Next and Mono keep `0` and `O`, and `1`, `l` and `I`, apart.

### Not checked yet

- No walk-through with TalkBack has been done yet, neither on a phone nor on a tablet.
- Large font sizes, split screen and rotation have not been checked through all core flows.
- The release build of 0.1.0 has not been confirmed on a real phone yet.

The first two are part of the accessibility, large font and tablet pass that is planned for 1.0; see the
[Roadmap](/docs/roadmap/).

## This website

### Built for

- **Keyboard.** Everything can be reached with the Tab key, in the order of the page, and the focused element has
  an outline: `#5b3fd0` on the light page (6.85:1) and `#b9a4ff` on the dark page (8.12:1). The outline stays in
  forced-colours mode.
- **Contrast.** Text has at least 4.5:1 against its background in the light and in the dark theme, large text at
  least 3:1. The site's build check measures this on every page when a browser is available.
- **Small screens and large text.** The pages work at a width of 320 px and at 200 % text size without scrolling
  sideways. Code blocks and the row of screenshots scroll inside themselves and can be reached with the keyboard.
- **Without JavaScript** every page can be read, and the footer links to every part of the site.
- **Images.** Screenshots have a text alternative. Status marks on the home page are a glyph with a word.
- **Links that open a new tab** are marked with an arrow and say so to a screen reader.
- **Reduced motion** is respected.

### Known not to work yet

- The site has not been tested with a screen reader, and not on real phones or tablets. The checks so far are
  automated ones in Chromium and a walk through the pages with the keyboard.
- Without JavaScript the menu button on small screens, the search and the theme switch do nothing, and the site
  shows its light theme.
- Screenshots are pictures of the app. The text inside them does not grow with the text size; the text alternative
  and the caption say what they show.

## Report a problem

Open an issue in the project's repository:
[github.com/johnnycube/poctos/issues](https://github.com/johnnycube/poctos/issues). Say what you tried, what
happened, and which device, Android version and assistive technology you use.

While the repository is private, its issues are closed to the public. Until then, use the contact on the
[imprint page](https://johanneskueber.com/imprint/).
