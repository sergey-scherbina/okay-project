---
id: context
kind: context
title: Project context
status: open
created: 2026-12-14T21:50:37Z
updated: 2026-12-14T22:38:37Z
---

# okay-project - current context

**What it is.** A universal project-history tool: a project is an append-only journal plus the fold of its events. Scala 3, compiled to Scala Native (`./okay`, no JVM).

**Status.** v0.10. `SPEC.md` is the source of truth for the format; `schema/journal.schema.json` is the machine-readable event schema.

## Core model

- History: `.okay-project/journal.jsonl`, one JSON event per line, hash-chained via `prev` (SHA-256 of the previous raw line), contiguous `seq`. Appends are locked (`journal.lock`) and validated under the lock. No rewriting: a correction is a new event.
- State = `Fold.fold(events)`: repos, worktrees, tasks, sessions, notes, docs.
- Snapshot cache: `.okay-project/snapshot.json` holds the folded state at one journal prefix, pinned to that line's hash. Invalid or stale caches are ignored; reads replay the tail. `okay snapshot [show|capture|clear]`; `doctor` compares cache+tail with a full fold.
- History merge: `okay history merge <journal|project> [--dry-run]` keeps the shared prefix, orders the two tails by time (symmetric), dedupes by payload identity, rebuilds `seq`/`prev`, backs up the old journal and validates the result.
- Watch: `okay watch [--interval MS] [--once]` polls the markdown files and imports edits through the same `doc sync` core.
- Events: `project.init|rename`, `repo.add|remove`, `worktree.add|retarget|remove`, `task.open|close`, `session.start|end`, `note.add`, `doc.put|close|reopen|archive`.
- `Schema.scala` is the source of truth for the JSON Schema; `okay schema [--write]` prints or writes it.

## Documents

`.okay-project/*.md`: `backlog`, `sprint`, `context` (one active each), `issues/`, `specs/`, `chats/`.

- Files are views; every body version is a `doc.put` event and nothing is pruned.
- Frontmatter is tool-owned.
- `doc sync` imports edits from files, `doc render` writes them back.
- `doc show --at SEQ` reads an old version; `doc history` lists every version; `doc diff [--from SEQ] [--to SEQ]` prints a unified diff.
- Backlog and sprint are checklists parsed from the body (`okay backlog|sprint`).
- `doc close` checks the document's item in the active backlog and sprint; `doc reopen` unchecks it (`--no-lists` or `OKAY_NO_LIST_SYNC=1` disables). Separate events, not atomic.
- Archiving frees a document's path and file; `sync` and `render` skip archived docs; singleton ids dedupe (`sprint-2`).

## Context layers

- `context.md` - the compact latest truth, rewritten at the end of each session. Every previous version is kept; `okay context history|diff` shows them.
- `chats/<session>.md` - raw, append-only session logs.

A new session starts from `okay context`, logs to its chat, and ends by rewriting the context.

## Code

`src/main/scala/okayproject/`: `Json`, `Model`, `Codec`, `Markdown`, `Checklist`, `Journal`, `Fold`, `Sha256`, `Time`, `Util`, `Git`, `Diff`, `Snapshot`, `Schema`, `ListSync`, `Cli`, `Main`. Tests in `test/okayproject` (96). Skills in `skills/okay-project` and `skills/okay-context`.

## Open work

- Sprint 2 (history and automation): `export-and-import-a-project`, `undo-command`, `git-hooks-that-append-automatically`, `automatic-snapshot-refresh`.
- Backlog also holds `remote-sync`.
- Run `okay sprint` / `okay backlog` for the live picture.

## Build

```bash
scala-cli test .
scala-cli --power package . --platform scala-native --native-mode release-fast -o okay --force
```
