---
id: undo-command
kind: issue
title: Undo command
status: open
created: 2026-12-14T22:35:55Z
updated: 2026-12-14T22:35:55Z
---

# Undo command

A mistaken append is currently corrected by hand-writing a compensating event. Make that a first-class operation.

## Acceptance

- `okay undo <seq>` appends a compensating event (never deletes history).
- Supported for the reversible events (task open, doc put to a previous body, note add).
- The original event stays in the log and the undo is visible in `okay log`.
