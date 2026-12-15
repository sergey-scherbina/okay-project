---
name: okay-project
description: Work with a project whose history lives in .okay-project/journal.jsonl - read its state, log, tasks, sessions, notes and git worktrees, and append events through the okay CLI. Use when a project has a .okay-project directory, when asked to record work in project history, or when coordinating several agents on one workspace.
---

# okay-project

A project is its history. `.okay-project/journal.jsonl` is an append-only log
of events; the current state is the fold of that log. The `okay` CLI is the
only writer. Never edit the journal by hand.

## Find the project

From the working directory, the project root is the nearest ancestor with
`.okay-project/journal.jsonl`. `okay` searches upward automatically; pass
`--root DIR` to point elsewhere.

```bash
okay status --json     # current state + live git info, machine readable
okay log --limit 30    # recent history, to recover context
okay snapshot          # state cache status (ignored if invalid)
okay history merge <journal|project>  # combine a fork (backs up first)
okay watch             # import markdown edits while you work
```

## Record work

```bash
# claim the work before starting it
okay task open "Fix login redirect" --worktree api-feature-login

# isolated workspace for the work (records it; --git also creates it)
okay worktree add api feature/login --git --base main

# decisions, not chatter
okay note "redirect loop came from a stale cookie" --tag debug

# finish with the outcome
okay task close fix-login-redirect --outcome "fixed, tests added"
```

An agent session can be recorded too:

```bash
okay session start claude --task fix-login-redirect
okay session end claude --summary "fixed and tested"
```

## Discover what exists

```bash
okay repo list
okay worktree list
okay task list
okay status
```

Ids are stable and readable (`api-feature-login`, `fix-login-redirect`). Use
`--json` when you need to parse output.

## Documents

Backlog, sprint, issues and specs are markdown files under `.okay-project/`,
and every version is in the history.

```bash
okay doc new issue "Login redirect loop"
okay doc new spec "Auth model"
okay doc new backlog "Backlog"
okay doc new sprint "Sprint 1"

okay doc list                 # all docs
okay doc list --kind issue --status open
okay doc show login-redirect-loop
okay doc show login-redirect-loop --at 12    # the version at event 12
okay doc history login-redirect-loop         # every version
okay doc diff login-redirect-loop            # last change
```

Edit the markdown body with any editor, then reconcile:

```bash
okay doc sync          # each change becomes a doc.put event
okay doc sync --check  # report only; exit 1 when dirty
okay doc render        # rewrite files from the history
okay doc close <id> --outcome "done"
okay doc archive <id>
```

Frontmatter (`id`, `kind`, `title`, `status`, dates) is managed by the tool.
A changed `title` is imported by `sync`; `status`/`kind` changes are ignored
with a warning - use `doc close`/`doc archive` instead. A file dropped into
`issues/` or `specs/` is imported as a new document on the next `sync`.

The active backlog and sprint are checklists over documents:

```bash
okay backlog                 # items with their document status
okay backlog add <doc-id>
okay backlog done <doc-id>
okay sprint add <doc-id>
okay sprint done <doc-id>
```

`okay doc reopen <id>` reopens a closed document; an archived one stays frozen.

For the two-layer working context (one compact canonical context plus raw
per-session chat logs), see the `okay-context` skill:

```bash
okay context                 # read the current state first
okay chat new --id <session>
okay chat append <session> "..."
okay context set --file <new-state.md>   # the end result of a session
```

## Rules

- Only append through `okay`. If `okay` is missing, read the journal read-only
  and say so; do not write.
- One event expresses one fact. Prefer `task`/`note`/`worktree` events over
  free-form prose.
- Check `okay doctor` when something looks inconsistent (broken hash chain,
  a recorded path that no longer exists).
- Worktrees live by default under `<repo parent>/.okay-worktrees/<repo>/<id>`;
  `worktree list` shows the real paths.
- The journal is shared. Event appends are locked, but do not run two
  conflicting git operations on the same worktree.
