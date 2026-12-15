---
id: context
kind: context
title: Project context
status: open
created: 2026-12-14T21:50:37Z
updated: 2026-12-15T21:28:42Z
---

# okay-project - current context

**What it is.** A universal project-history tool: a project is an append-only journal plus the fold of its events. Scala 3, compiled to Scala Native (`./okay`, no JVM). Published at github.com/sergey-scherbina/okay-project.

**Status.** v0.15. `SPEC.md` is the source of truth for the format; `schema/journal.schema.json` is the machine-readable event schema (generated from `Schema.scala`).

## Core model

- History: `<dir>/journal.jsonl` (`<dir>` = `.okay/project`, here the legacy `.okay-project`), one JSON event per line, hash-chained via `prev`, contiguous `seq`. Appends are locked and validated under the lock. Corrections are new events.
- State = `Fold.fold(events)`: repos, worktrees, tasks (with claims), sessions, notes, docs, facts.
- Events: `project.init|rename`, `repo.add|remove`, `worktree.add|retarget|remove`, `task.open|close|claim|heartbeat|release`, `session.start|end|focus`, `note.add`, `doc.put|append|close|reopen|archive`, `state.patch|reset`.
- Claims: one agent per task; stale 45 min after the last heartbeat (computed from event timestamps); `force` takes over a live claim; close releases.
- Facts (`okay state`): one JSON object, RFC 7396 merge patches, full history.
- Branches merge in git: `okay install` writes `<dir>/.gitattributes` and git drivers; `okay merge-driver journal` merges the journal like `history merge`, the view driver keeps our markdown and marks it so the next `doc sync` re-renders it from the merged history.
- Snapshot cache (`snapshot.json`, version 2) is derived and disposable; `doctor` checks cache + tail against a full fold.
- Archives: `okay export --to <file>` writes the raw journal plus every markdown/git-metadata file (paths relative to the metadata dir); `okay import <file> [--root DIR]` restores it into a new project, refusing to overwrite one and rejecting paths outside the metadata dir. The cache, lock and backups are not archived.
- All of the metadata directory is committed to git (only `journal.lock` and `bin/okay-local` are ignored); `okay commit` commits it alone, and the SessionStart/SessionEnd hooks run it (`OKAY_NO_COMMIT=1` to opt out). The Stop hook's context request is recorded in the session chat, not in a side file.

## Documents

`.okay-project/*.md`: `backlog`, `sprint`, `context` (one active each), `issues/`, `bugs/`, `specs/`, `chats/`, `contexts/` (task contexts). Files are views; `doc sync` imports edits (skipping archived docs), `doc render` writes them back. Chat logs grow by `doc.append`. `doc close|reopen` checks/unchecks the item in the active backlog and sprint.

## Agent integration

- Two context layers per task: the project context plus a task context (`contexts/<task>.md`, `okay task context <id>`), created with every task, issue and bug. Each task runs in the `okay-task` subagent: it starts from `okay task brief <id>` and rewrites the task context before returning; the main agent alone rewrites the project context. Interactively, `okay focus <id>` (`/focus`, `--new <title>` creates the task) points the session at one task: the conversation goes on as usual, but the Stop hook and the per-prompt reminder ask for the task context instead of the project context until `okay focus --clear`. `task claim` on an issue/bug opens its task; `doc close` closes task and task context.

- Metadata directory: `.okay/project/` in every project except this one, which keeps `.okay-project/` (both are read; stored doc paths are relative to the metadata directory, so a `git mv` between them needs no event).
- Other projects use the global `okay` directly (install global mode: hooks `okay hook ... || true`, MCP `okay mcp`, global skills); this repo uses `okay install --launcher`.

- `okay install`: global mode by default when `okay` is on PATH; otherwise (or with `--launcher`) a committed launcher `<dir>/bin/okay` (global `okay` first, else `okay-local`); skills embedded in the binary written to `.claude/skills/`, Claude Code hooks in `.claude/settings.json`, MCP server `okay` in `.mcp.json`, a protocol block in `AGENTS.md`; `--plugins` adds agent-plugins at `.agents/plugins`; `--global --bin` installs to `~/.local/bin` and `~/.claude/skills`.
- `install.sh`: uses a global `okay` if present, otherwise downloads the release binary (or builds from source) and installs it project-locally.
- Hooks: SessionStart records `cc-<8>` session + chat and briefs; Stop syncs docs and asks once (per 10 events) for a context rewrite; SessionEnd ends the session and captures the snapshot; `--log-prompts` logs prompts to the chat.
- `okay state` is the only fact store: the `okay-state` MCP and rozum `state.*` were retired on 2026-12-15 and their data imported (rozum, okay, okay-mall run okay-project too). `okay` is installed globally in `~/.local/bin`.
- Disciplines from agent-plugins map onto okay: boards -> backlog/sprint, BUGS.md -> bug docs, claim files -> task claims, state.json -> `okay state`.

## Code

`src/main/scala/okayproject/`: `Json`, `Model`, `Codec`, `Markdown`, `Checklist`, `Journal`, `Fold`, `Sha256`, `Time`, `Util`, `Git`, `Diff`, `Snapshot`, `Schema`, `ListSync`, `Archive`, `Cli`, `Main`, `Install`, `Hooks`, `Mcp`, `Skills` (skills and the `okay-task` subagent from `agents/`, generated by `scripts/embed-skills.sh`). Tests in `test/okayproject` (153).

## Open work

- Sprint 2: `undo-command`, `git-hooks-that-append-automatically`, `automatic-snapshot-refresh`; backlog also holds `remote-sync`.
- Next candidates: hooks for other agents (Codex, opencode, Gemini CLI), `task claim --worktree` tying claims to git branches.

## Build

CI (`.github/workflows/ci.yml`) runs the tests and builds `okay-{linux,darwin}-{x86_64,arm64}`; publishing a GitHub release attaches them.

```bash
scala-cli test .
scala-cli --power package . --platform scala-native --native-mode release-fast -o okay --force
./okay install --bin ./okay     # refresh the project-local copy and skills
```
