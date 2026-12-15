---
id: git-hooks-that-append-automatically
kind: issue
title: Git hooks that append automatically
status: open
created: 2026-12-14T22:35:55Z
updated: 2026-12-14T22:35:55Z
---

# Git hooks that append automatically

Record what happens in the repository without asking the agent to remember.

## Acceptance

- `okay hooks install` writes post-checkout / post-commit / post-merge hooks that append `worktree.*` and `note.add` events.
- Hooks are idempotent and removable (`okay hooks uninstall`).
- A hook failure never blocks the git operation.
