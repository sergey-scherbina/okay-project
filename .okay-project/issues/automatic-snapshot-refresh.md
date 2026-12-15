---
id: automatic-snapshot-refresh
kind: issue
title: Automatic snapshot refresh
status: open
created: 2026-12-14T22:35:55Z
updated: 2026-12-14T22:35:55Z
---

# Automatic snapshot refresh

The snapshot cache is only written by an explicit `okay snapshot capture`. Refresh it when it is cheap and useful.

## Acceptance

- After an append, if the cache exists and is more than N events behind, it is refreshed under the same lock.
- A corrupt cache is rebuilt on the next successful append.
- Doctor still verifies cache + tail against a full fold.
