---
id: bug-documents
kind: issue
title: Bug documents
status: open
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:37:51Z
---

# Bug documents

From the bugs skill: a durable bug ledger, as documents with history.

## Acceptance

- Doc kind `bug` under `.okay-project/bugs/`, created with a repro/expected/actual template.
- `okay doc list --kind bug --status open` is the ledger; `doc close --outcome` records the fix.
