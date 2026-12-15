---
id: history-merge
kind: issue
title: History merge
status: closed
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T22:29:10Z
outcome: history merge with payload identity, common prefix, symmetric tail order, dedupe, chain rebuild, backup and merge note
---

# History merge

Two journals of the same project (for example two machines) cannot be combined today because `seq` and `prev` form a chain.

## Acceptance

- An explicit `okay history merge <journal>` operation.
- Merged events keep their identity and are renumbered deterministically.
- Conflicts (two different events with the same seq) are reported, not silently dropped.

## Design note (v0.9)

Event identity is the SHA-256 of `ts + actor + type + data` (position and chain excluded). Merge keeps the common prefix once, orders the two tails by their first timestamp (symmetric), drops exact duplicates, then rebuilds `seq`/`prev`. The result must fold or nothing is written. The old journal is backed up and a `note.add` records the merge.
