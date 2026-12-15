---
id: export-and-import-a-project
kind: issue
title: Export and import a project
status: closed
created: 2026-12-14T22:35:55Z
updated: 2026-12-15T18:29:33Z
outcome: okay export --to FILE / okay import FILE [--root DIR]: raw journal + markdown/git metadata as JSON, metadata-relative paths, refuses overwrite, rejects traversal and reserved paths; 9 Archive tests
---

# Export and import a project

Move a project between machines without git: export the journal and documents as one archive, import it elsewhere.

## Acceptance

- `okay export --to <file>` writes a self-contained archive (journal + markdown + schema version).
- `okay import <file>` restores it, refusing to overwrite an existing project.
- Round-trip test: export then import gives the same folded state.
