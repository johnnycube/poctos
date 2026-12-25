# 0004: The demo cluster is made up inside the app

Status: accepted (25 December 2026)

## Context

poctos shows nothing without a Talos cluster. People who want to look at it first, and people who check it, have none at hand.
The debug builds had three demo clusters from the test fakes, which no release may contain.

## Decision

- The demo is code of the app, in the module `data-demo`, and in every build. It depends on `domain` alone, so it can reach
  no client, no database and no vault.
- It is made up and answers inside the app. A public demo cluster on a server would need a key in the app, a network and
  someone who looks after it, and would let strangers write to one machine.
- It comes on request, behind the lock, and is a cluster like any other from there on: a row, a session, a removal. It is known by its id,
  `demo-cluster`, never by its name.
- Its reboot and shutdown pass the write window, the prompt and the typed hostname unchanged. An easier way for the demo would
  be a branch in the code that guards real machines, and would teach people a step that is not there.
- Its actions are logged in memory. The log in the database keeps its newest rows, and the demo's would push real ones out.
- The debug builds use the same demo, so what is tried in a debug build is what a release has.

## Consequences

- The release has code that only the demo uses. A test holds that it opens no socket and resolves no name, another that nothing
  of it reaches the vault or the database but its one row.
- A screen that shows a cluster has to say that it is the demo, by a word.
- The demo proves nothing about TLS, certificates or apid. Checks of those still need a cluster.
- A new call in `ClusterSession` needs an answer in the demo too: it does not compile without one.
