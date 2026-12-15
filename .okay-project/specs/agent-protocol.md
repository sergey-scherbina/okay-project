---
id: agent-protocol
kind: spec
title: Agent protocol
status: open
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T21:37:19Z
---

# Agent protocol

An agent works through the CLI, never by editing the journal.

1. `okay status --json` - find the project and read the state.
2. `okay log --limit 30` and `okay doc list` - recover context after a fresh start.
3. `okay task open "<what>"` - claim the work.
4. `okay worktree add <repo> <branch> --git --base <main>` - isolate it.
5. `okay note "<decision>"` - record decisions, not chatter.
6. Edit documents, `okay doc sync`, `okay doc close <id> --outcome ...`.
7. `okay task close <id> --outcome ...`.

If `okay` is missing, read the journal read-only and do not append.
