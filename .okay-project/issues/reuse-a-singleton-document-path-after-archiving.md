---
id: reuse-a-singleton-document-path-after-ar-2
kind: issue
title: Reuse a singleton document path after archiving
status: closed
created: 2026-12-14T22:35:55Z
updated: 2026-12-14T22:36:25Z
outcome: path uniqueness ignores archived docs; sync and render skip them; doc new may overwrite their file
---

# Reuse a singleton document path after archiving

Archiving the active `sprint` (or `backlog`, `context`) left its path and file taken, so a new sprint could not be created at `.okay-project/sprint.md`.

## Outcome

Path uniqueness now ignores archived documents, `doc sync` and `doc render` skip them, and `doc new` may overwrite a file owned by an archived document.
