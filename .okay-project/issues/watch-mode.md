---
id: watch-mode
kind: issue
title: Watch mode
status: closed
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T22:29:10Z
outcome: okay watch [--interval MS] [--once] polls doc sync; no WatchService dependency
---

# Watch mode

`okay watch` observes `.okay-project/` and appends `doc.put` events when markdown files change, so agents do not need to remember `doc sync`.

## Acceptance

- Debounced file changes.
- Never writes an event that `doc sync` would not.
- Stops cleanly on SIGINT.

## Design note (v0.9)

Polling instead of `java.nio.file.WatchService` (not dependable on Scala Native): `okay watch [--interval MS] [--once]` reuses the `doc sync` core. Ctrl-C stops it; a stale lock is recovered after 30s.
