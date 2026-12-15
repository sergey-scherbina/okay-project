---
id: all-project-state-in-git
kind: issue
title: All project state in git
status: closed
created: 2026-12-15T07:08:07Z
updated: 2026-12-15T07:08:07Z
outcome: done 2026-12-15
---

# All project state in git

Operator 2026-12-15: all project state must be committed to git.

## Done

- Everything under `.okay-project/` is committed, the snapshot too; only `journal.lock` (a mutex) and `bin/okay-local` (the tool) are ignored. `okay install` drops the old `snapshot.json` / `.hook-state/` ignore lines.
- The Stop hook keeps no file of its own: its context-rewrite request is appended to the session chat.
- `okay commit` commits `.okay-project/` only (other staged work untouched, nothing during a merge/rebase, index restored if a hook refuses); SessionStart (leftovers) and SessionEnd call it; `OKAY_NO_COMMIT=1` turns that off; nothing is pushed.
- rozum: the shared-checkout guard allows `.okay-project/` (5b2b165, test case 3b); okay: `.claude/settings.json` and `.claude/skills/` tracked (6b4674d4b); okay-mall: snapshot committed.
