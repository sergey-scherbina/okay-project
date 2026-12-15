---
id: remote-sync
kind: issue
title: Remote sync
status: open
created: 2026-12-14T22:35:55Z
updated: 2026-12-14T22:35:55Z
---

# Remote sync

Share one project history between machines without manual merge files.

## Acceptance

- `okay remote add <name> <url>` and `okay push` / `okay pull`.
- Pull merges the remote journal with `history merge` and reports conflicts.
- No daemon required; the journal stays plain text.
