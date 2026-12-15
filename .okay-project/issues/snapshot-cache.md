---
id: snapshot-cache
kind: issue
title: Snapshot cache
status: closed
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T22:12:09Z
outcome: snapshot.json cache at a hash-pinned prefix; load replays the tail; doctor verifies; explicit capture/clear
---

# Snapshot cache

Folding the whole journal on every command is O(n). Add a `snapshot.capture` event and a cached `snapshot.json` holding the folded state at a seq, then replay only the tail.

## Acceptance

- `okay doctor` verifies the cache against a full fold.
- A corrupt cache is ignored and rebuilt.
- No behaviour change for short histories.

## Design note (v0.6)

The cache is not an event: it is derived data, so `snapshot.capture` was dropped. `snapshot.json` stores the folded state at a journal prefix plus the SHA-256 of that line. It is trusted only while the hash matches; otherwise it is ignored. `okay snapshot capture` writes it, `okay snapshot clear` deletes it, and `okay doctor` replays from the cache and compares with a full fold. No automatic refresh yet.
