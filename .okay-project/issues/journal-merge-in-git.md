---
id: journal-merge-in-git
kind: issue
title: Journal merge in git
status: closed
created: 2026-12-15T07:25:06Z
updated: 2026-12-15T07:25:06Z
outcome: done in v0.13
---

# Journal merge in git

All project state is committed, so two branches that both append to the journal conflict in a text merge and break the hash chain.

## Done (v0.13)

- `okay merge-driver journal`: git merge driver applying the `history merge` rules (shared prefix, tails by time, duplicates dropped, chain rebuilt); fails (git conflict) when the result does not fold.
- `okay merge-driver view`: keeps our side of a markdown view and lists it in `<git dir>/okay-stale-views`; `doc sync` renders listed docs from the merged history instead of importing them (`stale` under `--check`).
- `okay install` writes `<dir>/.gitattributes` and defines the drivers in `.git/config`.
- Verified with real `git merge` and `git rebase` on branches that both appended.
