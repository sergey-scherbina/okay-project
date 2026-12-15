---
id: history-format
kind: spec
title: History format
status: open
created: 2026-12-14T21:37:07Z
updated: 2026-12-15T07:19:30Z
---

# History format

The project is an append-only journal plus the fold of its events.

- Journal: `<dir>/journal.jsonl`, where `<dir>` is `.okay/project` (default) or the legacy `.okay-project` (whichever holds a journal), one compact JSON event per line.
- Envelope: `seq`, `ts`, `actor`, `type`, `data`, `prev`.
- `prev` is the SHA-256 of the previous raw line, so the history is tamper-evident.
- State is `fold(events)` and is never edited directly.
- Appends are serialized by `<dir>/journal.lock`; an event is validated under the lock before it is written.
- There is no undo: a correction is a new event.

See `SPEC.md` sections 4-6.
