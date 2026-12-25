---
title: Settings
description: "The settings of the poctos app: the size of rows and keys, Compact or Large, which makes every line of a log at least 48 dp high."
weight: 14
---

The app's settings hold one choice: the size of rows and keys. It applies at once and is kept on the phone. It belongs to
the app, not to a cluster.

## Open the settings

Tap **Settings** at the foot of Home, beside **About**. It is there with clusters and without, on a phone and on a tablet.
Back, the arrow or Esc leaves the settings.

{{< screenshot src="feature-shell/settings/compact-dark.png" alt="Settings: Appearance with Rows and keys, a choice of Compact, More lines on the screen, the default, which is chosen, or Large, Every row and key you can tap is at least 48 dp high" caption="The settings on a phone" >}}

## Rows and keys

| Choice | What you get |
| --- | --- |
| Compact | More lines on the screen. The default |
| Large | Every row and key you can tap is at least 48 dp high |

Large is for the rows of text you can tap, which are close together otherwise: in poctos these are the lines of a
[log](../logs/). Other buttons and rows are at least 48 dp high with either choice.

{{< screenshot src="feature-logs/logs-large-rows/medium-light.png" alt="The log of kubelet with Large chosen: each line stands alone in a row of 48 dp, with space above and below it" caption="A log with large rows, on a small tablet" >}}

## Accessibility

Each choice is a radio button that a screen reader speaks with its meaning, for example "Large, Every row and key you can
tap is at least 48 dp high". Every row is at least 48 dp high and grows with the font size. With a keyboard, Tab reaches each
choice and the space bar or Enter takes it.

{{< screenshot src="feature-shell/settings/large-font-light.png" alt="The settings at twice the font size on a narrow phone: every line wraps between words" caption="Twice the font size on a 320 dp wide phone" >}}

## Where the settings are kept

The settings are a small file in the app's private storage, outside the vault and the database. They are not a secret: the
file holds your choice and nothing about your clusters. It is excluded from Android backup and device transfer, and
uninstalling poctos deletes it.

If the phone cannot save a choice, for example because its storage is full, poctos says so under the setting and keeps
the choice it had. If the file is damaged, poctos sets rows and keys to Compact.
