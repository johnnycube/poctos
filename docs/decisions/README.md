# Decisions

Why some things are as they are. A record is short: what the question was, what was decided, and what follows from it. A decision
that changes gets a new record, and the old one says which. The decisions about the product are in the [spec](../spec.md),
"Summary and decision log", what is planned in the [roadmap](../ROADMAP.md).

| | Decision |
| --- | --- |
| [0001](0001-talos-client-key-storage.md) | The Talos client key stays PEM, sealed in the vault |
| [0002](0002-tools-without-plugins.md) | Checks run from pinned artifacts, not from Gradle plugins |
| [0003](0003-google-play-with-its-own-key.md) | Google Play gets a signing key of its own |
| [0004](0004-demo-cluster.md) | The demo cluster is made up inside the app |
| [0005](0005-releases-signed-locally.md) | GitHub builds a release, the maintainer signs it on their own computer |
| [0006](0006-one-release-for-both-channels.md) | One release goes to GitHub and Google Play together |
