# okay-project specification

Status: **v0.15**, implemented by the `okay` CLI.
Language: Scala 3, compiled to Scala Native.

## 1. The idea

A project is not a directory. A project is **a history**, plus the state that
history implies.

okay-project records that history in an append-only journal and derives the
current state by replaying it. The CLI, an AI agent and a human all read the
same journal and append through the same protocol. Nothing else is the source
of truth.

Two rules follow:

1. **History is the only truth.** State is a function of history; it is never
   edited directly.
2. **A project is a workspace.** It holds zero or more repositories, each with
   zero or more worktrees, markdown documents (backlog, sprint, issues, specs),
   tasks, sessions and notes. A single-repo project is just the `N = 1` case.

The tool defines the *structure* of that history and a few basic utilities. It
does not impose a workflow: tasks, sessions, notes and documents are there if
you need them.

## 2. Design principles

- **Append-only.** No event is modified or deleted. A correction is a new
  event.
- **Deterministic replay.** `fold(events)` is a pure function; the same journal
  always yields the same state.
- **Portable.** Plain JSONL text plus markdown: readable, diffable, easy to back
  up. No database.
- **Substrate-agnostic.** git is optional. The journal never requires it; git
  is used only for worktree utilities and live status.
- **Agent-first.** Machine-readable output (`--json`), readable ids, and a
  skill that documents the protocol for any AI.
- **One binary.** Scala 3 → Scala Native, no runtime dependencies.

## 3. Layout

```
<project root>/
  .okay/project/
    journal.jsonl     append-only event log   (source of truth)
    journal.lock      transient lock during appends (not committed)
    snapshot.json     state cache at a journal prefix (derived, committed)
    backlog.md        markdown documents (views of the history)
    sprint.md
    issues/
      <id>.md
    bugs/
      <id>.md
    specs/
      <id>.md
    chats/
      <id>.md
    bin/              launcher mode only (see Agent integration)
      okay            launcher (committed): global okay, else okay-local
      okay-local      project-local binary (not committed)
  .claude/            written by `okay install`: skills, hooks (settings.json)
  .mcp.json           written by `okay install`: the `okay` MCP server
```

**Everything under `.okay/project/` is project state and is committed to git**,
except `journal.lock` (a mutex that exists only during an append) and
`bin/okay-local` (the tool, not state). `okay commit` commits `.okay/project/`
and nothing else; the session hooks call it (see Agent integration).

**The metadata directory** is `.okay/project/` for new projects. A project
made before v0.12 (or with `okay init --legacy-dir`) uses `.okay-project/`;
okay-project's own repository keeps that name. A root's directory is the one
that holds a `journal.jsonl` (`.okay/project` is checked first). A stored
document path that begins with either name is relative to the metadata
directory, wherever it is: renaming `.okay-project/` to `.okay/project/` (for
example with `git mv`) needs no event, and documents compare by the part after
the directory name (`Journal.docKey`). New documents are stored under the
current directory's name.

The root is found by walking up from the current directory until
`.okay/project/journal.jsonl` exists. `--root DIR` overrides the search.

## 4. The journal

- UTF-8 text, one compact JSON object per line, LF-terminated. Empty lines are
  ignored.
- Lines are canonical: written by `okay`, never reformatted. The hash chain is
  over the raw line bytes.
- Envelope:

```json
{"seq":0,"ts":"2026-12-14T09:30:00Z","actor":"cli:sergiy","type":"project.init","data":{"name":"demo"},"prev":""}
```

| field   | type   | meaning |
|---------|--------|---------|
| `seq`   | long   | 0-based position, contiguous |
| `ts`    | string | UTC time, ISO-8601 with seconds (`2026-12-14T09:30:00Z`) |
| `actor` | string | who recorded it; convention `cli:<user>`, `agent:<model>`, `hook:<name>` |
| `type`  | string | dotted event name |
| `data`  | object | event payload |
| `prev`  | string | hex SHA-256 of the previous raw line; `""` for the first event |

**Hash chain.** `prev(i) = sha256(line(i-1))`. Editing any earlier line breaks
every later link, and `okay doctor` reports it. The chain does not protect the
last line against an editor who also rewrites `prev`s; treat the journal as
tamper-evident, not signed.

**Concurrency.** An append takes `.okay/project/journal.lock` (create-file
lock, retry every 50 ms, stale after 30 s, give up after ~10 s). Readers need
no lock. Validation runs while the lock is held, so a rejected event is never
written.

**No rewriting.** There is no `undo`. Record a compensating event instead.
The one explicit exception is `history merge` (§ below), which rebuilds the
chain after combining two journals and leaves a backup.

**Merging.** `okay history merge <journal|project>` combines a forked history. The shared prefix is kept once, the two tails follow it (ordered by their first
timestamp, so the result does not depend on which side is local), exact
duplicates are dropped, and `seq`/`prev` are rebuilt. The merged history must
fold, otherwise nothing is written. The old journal is copied to
`journal.jsonl.bak-<ts>`, the snapshot cache is cleared, and a note records the
merge.

**Merging in git.** Two branches that both appended to the journal would
conflict in a text merge and break the chain, so `okay install` writes
`<dir>/.gitattributes` (committed):

```
journal.jsonl merge=okay-journal
snapshot.json merge=okay-view
*.md merge=okay-view
```

and defines both drivers in the clone's git config
(`okay merge-driver journal|view %O %A %B %P`; a clone without them falls back
to git's text merge). The journal driver applies the rules above to ours and
theirs (no backup and no note: the merge commit is the record) and fails, so
git reports a conflict, when the result does not fold. The view driver keeps
our side and, for a markdown document, lists it in `<git dir>/okay-stale-views`;
the next `doc sync` (also run by the Stop hook) renders listed documents from
the merged history instead of importing them, reports them as `stale` under
`--check`, and then clears the list. The snapshot cache needs nothing: it is
ignored when it does not match the journal. The same applies to rebase,
cherry-pick and stash.

## 5. Event catalog (v0.11)

Every `data` field is optional unless marked required.

The machine-readable JSON Schema of an event is generated from the same catalog
into `schema/journal.schema.json` (`okay schema --write`); the schema document in
`Schema.scala` is the source of truth and a test validates one sample event of
every type against it.

| type | data | effect on state |
|------|------|-----------------|
| `project.init` | `name` req | creates the project; must be the first event |
| `project.rename` | `name` req | changes the project name |
| `repo.add` | `repo` req, `path` req, `kind` (`git`/`dir`, default `git`), `url`, `defaultBranch` | registers a repository |
| `repo.remove` | `repo` req | unregisters a repository; fails if it has worktrees |
| `worktree.add` | `worktree` req, `repo` req, `path` req, `branch` req, `purpose` | registers a worktree |
| `worktree.retarget` | `worktree` req, `branch` req | changes the branch recorded for a worktree |
| `worktree.remove` | `worktree` req | unregisters a worktree |
| `task.open` | `task` req, `title` req, `worktree`, `parent` | opens a task |
| `task.close` | `task` req, `outcome` | closes an open task and drops its claim |
| `task.claim` | `task` req, `agent` req, `force` (bool), `next` | claims an open task for an agent |
| `task.heartbeat` | `task` req, `agent`, `progress`, `next` | refreshes the claim's heartbeat |
| `task.release` | `task` req, `reason` | drops the claim |
| `session.start` | `session` req, `agent` req, `task` | starts an agent session |
| `session.end` | `session` req, `summary` | ends an active session |
| `session.focus` | `session` req, `task` | focuses an active session on an open task (sets its `task`); without `task` clears the focus |
| `note.add` | `note` req, `text` req, `tags` (array), `scope` | appends a note |
| `doc.put` | `doc` req, `body`; new docs also `kind`, `title`, `path` | creates or updates a markdown document |
| `doc.append` | `doc` req, `text` req | appends a paragraph to a document body (chat logs) |
| `doc.close` | `doc` req, `outcome` | closes a document |
| `doc.reopen` | `doc` req | reopens a closed document |
| `doc.archive` | `doc` req | archives a document (terminal) |
| `state.patch` | `patch` req (object) | merges an RFC 7396 merge patch into the fact store |
| `state.reset` | - | empties the fact store |

**Claims.** A claim is `{agent, since, heartbeat, progress?, next?}`. It is
stale when the event being folded is more than 45 minutes after its last
heartbeat. `task.claim` is refused while another agent holds a live claim
(unless `force`), when the same agent already holds it, and on a closed task.
`task.heartbeat` is refused on an unclaimed task and from another agent.
Staleness is computed from event timestamps, so the fold stays deterministic.

**Fact store.** `facts` is one JSON object, empty at first. `state.patch`
applies RFC 7396: an object merges recursively, `null` deletes a key, anything
else replaces the value; an existing key keeps its position. A non-object patch
is refused. Every previous value can be recovered by folding a prefix.

`doc.append` adds `text` after a blank line (or as the whole body when empty)
without restating the body, so an append-only log costs its own size per entry.

`worktree.add` records a worktree; it does not require one to exist on disk.
The CLI's `--git` flag additionally creates/removes the real git worktree.

## 6. State and folding

State is:

```
name, createdAt,
repos:    id -> {path, kind, url?, defaultBranch?}
worktrees:id -> {repo, path, branch, purpose?}
tasks:    id -> {title, worktree?, parent?, status, outcome?, claim?}
sessions: id -> {agent, task?, active, summary?}
notes:    ordered list of {text, tags, scope?, ts}
docs:     id -> {kind, title, path, status, body, outcome?, createdAt, updatedAt}
facts:    one JSON object (the fact store)
lastSeq, eventCount
```

Folding is **ordered and strict**: the first event that does not fit is an
error carrying its `seq`. Invariants:

- the first event is `project.init`;
- ids are unique within a kind (and note ids across notes);
- `worktree.repo` must exist;
- a repository with worktrees cannot be removed;
- `task.worktree`, `task.parent` and `session.task` must exist;
- a task closes once, a session ends once;
- a task is claimed by at most one agent; a live claim is taken over only with `force`;
- doc paths are unique among non-archived documents; at most one active `backlog`, `sprint` and `context`;
  a closed doc can be reopened, an archived doc is frozen;
- unknown event types are rejected in v0.11 (see §13).

Commands validate an event against the folded state *before* appending it, so a
journal written through `okay` never violates these invariants. `okay doctor`
re-checks the whole history plus the recorded filesystem paths.

**Snapshot cache.** `.okay/project/snapshot.json` caches the folded state at one
journal prefix so reads replay only the tail. It is not history and never an
event: it holds `version`, `seq`, `lineHash` (SHA-256 of line `seq`) and the full
state. It is trusted only when the version matches, `lineHash` still matches that
line, and the decoded state points at exactly `seq`. Otherwise it is silently
ignored and the journal is folded from the start. `okay snapshot capture` writes
it, `okay snapshot clear` deletes it, and `okay doctor` replays from the cache and
compares the result with a full fold.

## 7. Markdown documents

The project's own planning artifacts are markdown documents, tracked in the
same history:

| kind | path | cardinality |
|------|------|-------------|
| `backlog` | `.okay/project/backlog.md` | one active |
| `sprint` | `.okay/project/sprint.md` | one active |
| `context` | `.okay/project/context.md` | one active |
| `chat` | `.okay/project/chats/<id>.md` | many |
| `issue` | `.okay/project/issues/<id>.md` | many |
| `bug` | `.okay/project/bugs/<id>.md` | many (created with a repro/expected/actual template) |
| `spec` | `.okay/project/specs/<id>.md` | many |
| `task-context` | `.okay/project/contexts/<task>.md` | one per task, id `context-<task>` |

**The file is a view; the history stores the body.** Every version of the
markdown body is an event, so `okay doc show <id> --at <seq>` recovers an old
version. Nothing is pruned: `okay doc history <id>` lists every version and
`okay doc diff <id> [--from SEQ] [--to SEQ]` prints a unified diff between two
of them (by default the previous version and the current one). Frontmatter is
generated by the tool and is tool-owned:

```markdown
---
id: login-loop
kind: issue
title: Login loop
status: open
created: 2026-12-14T09:00:00Z
updated: 2026-12-14T10:00:00Z
---

## Details

The body is free-form markdown.
```

Lifecycle: a doc is `open`, then `closed` (`doc.close`, with an optional
outcome) or `archived` (`doc.archive`, terminal). A closed doc can be reopened
with `okay doc reopen`; an archived one cannot.

Working with the files:

- `okay doc new <kind> "<title>"` appends the creation event and writes the file.
- Edit the body with any editor, then `okay doc sync`: it compares each file
  with the recorded body and appends a `doc.put` for every change. A file
  dropped into `issues/` or `specs/` (or `backlog.md`/`sprint.md`) is imported
  as a new document. `--check` reports without writing and exits `1` when dirty.
- `okay doc render [<id>]` rewrites the files from the history.
- A changed frontmatter `title` is imported too. `status`, `kind` and `id` in
  frontmatter are ignored with a warning: status changes go through
  `okay doc close|archive`.
- A missing file is reported by `sync` and recreated by `render`.
- Archiving frees a document's path and file: a new `sprint` can be created at
  `sprint.md` after the old one is archived. `doc sync` and `doc render` skip
  archived documents.

**Checklists.** The body of the active backlog and sprint is a markdown task
list. The first token after the checkbox is a document id when it names one:

```markdown
- [ ] login-loop  Login redirect loop
- [x] auth-model  Auth model
```

`okay backlog` / `okay sprint` (and their `add`, `done`, `undo`, `remove`
subcommands) rewrite those lines as new `doc.put` events. Items are parsed on
demand; they are not a separate stored structure.

Closing a document (`okay doc close`) also checks its item in the active backlog
and sprint, and `okay doc reopen` unchecks it. Each of those is a separate
`doc.put` event, so the close and the checklist edits are not atomic. Disable it
with `--no-lists` or `OKAY_NO_LIST_SYNC=1`.

### Two-layer context

Working context has two layers:

1. **Raw logs** - `chats/<session>.md`, one document per work session,
   grouped by session and written as the session goes: what was tried, run,
   read and decided, including dead ends. It is append-only
   (`okay chat append`).
2. **The canonical context** - `context.md`, exactly one active document: the
   most correct current state of the project in compact form. It is not a log:
   wrong or outdated statements are rewritten, not appended. Every new session
   starts by reading it.

The protocol: a session starts from `okay context`, works while appending to its
chat log, and ends by rewriting the context to the new correct state
(`okay context set`, or edit the file and `okay doc sync`). Updating the context
is the session's end result, not an afterthought.

The context stays short (about a page): what the project is, decisions that
still hold, current state, open questions. Detail belongs in specs, linked from
the context. `okay context show --at <seq>` reads an old version, and
`okay context history` / `okay context diff [--from SEQ] [--to SEQ]` show every
version and what changed between them. No version is ever discarded: the full
body of each one is an event in the journal.

### Task contexts

Every task has a context of its own next to the project context: a
`task-context` document `context-<task>` at `contexts/<task>.md`. A task here
is an okay task, an `issue` or a `bug`; `task open`, `doc new issue` and
`doc new bug` create its context from a template, and `task context <id> set`
creates a missing one (for tasks made before v0.14).

- The task context is to the task what the project context is to the project:
  rewritten, not appended - goal, done, next, decisions, open questions, the
  files that matter - so the next agent on the task resumes cold.
- `okay task brief <id>` prints what an agent starts a task from: the project
  context, the task (status, claim, the issue or bug body) and the task context.
- The agent working on a task rewrites its task context before it stops
  (`okay task context <id> set --file PATH`); it does not rewrite the project
  context. The agent that started it folds the result into the project context.
- `okay task claim <id>` on an open issue or bug first opens the task with the
  same id. Closing the issue or bug (`doc close`) closes that task; closing a
  task or its issue/bug closes the task context.
- In Claude Code each task runs in the `okay-task` subagent (installed by
  `okay install`, embedded in the binary from `agents/okay-task.md`), prompted
  with the task id.

**Focus.** An interactive session can work on one task instead of the whole
project: `okay focus <id>` (in Claude Code: `/focus <id>`). From then on the
conversation goes on as usual, prompt by prompt, but what it keeps true is the
task context, not the project context.

- `okay focus <id> [--session S]` records `session.focus`. The session is
  `--session` or `$OKAY_SESSION` (exported by the SessionStart hook). An open
  issue or bug gets its task first; the task context is created if missing;
  the task is claimed for the actor unless another agent holds a live claim
  (then a warning); the brief is printed.
- `okay focus --new <title...> [--id ID]` creates the task (and its context)
  and focuses on it: a task context is made interactively, by focusing first.
- `okay focus` shows the focus; `okay focus --clear` ends it. A session has at
  most one focus; focusing again moves it.
- While focused, the Stop hook asks for a task context rewrite instead of a
  project context rewrite, counting events since the focus began; the prompt
  hook adds a one-line reminder of the focus to every prompt; the SessionStart
  briefing (also on resume and compaction) shows the focus and its task context.

## 8. Identifiers

Ids are stable forever: they are part of the history.

| kind | default |
|------|---------|
| repo | chosen by the user |
| worktree | `--id`, else `slug("<repo>-<branch>")`, deduped `-2`, `-3`, … |
| task | `--id`, else `slug(title)` |
| session | `--id`, else `slug(agent)` |
| note | `slug(text, 24)` |
| doc | `--id`, else `slug(title)`; `backlog`/`sprint` use their kind |

`slug` lowercases, keeps letters and digits (including non-ASCII), turns every
other run into a single `-`, and trims to the length limit.

## 9. Paths

- Every recorded path (repo, worktree, doc) is stored relative to the project
  root when it is inside it, absolute otherwise, and resolved against the
  project root at use time.
- Documents live under `.okay/project/` (see §7).
- A worktree's default path is
  `<repo parent>/.okay-worktrees/<repo>/<worktree id>` (outside the repo, so it
  needs no `.gitignore` entry).

## 10. git integration

git is a substrate, not a requirement.

- `worktree add ... --git` runs
  `git -C <repo> worktree add [-b <branch>] <path> [<base>]`.
  If the journal append then fails, the created worktree is rolled back.
- `worktree remove <id> --git [--force]` runs
  `git -C <repo> worktree remove [--force] <path>`.
- `status` and `doctor` run read-only queries (`rev-parse`, `status
  --porcelain`). A missing path or a non-git directory is reported as
  `missing`/`not git`, never as a journal error.

## 11. CLI

```
okay init [--name N] [--legacy-dir]
okay status [--json]
okay log [--limit N] [--type PREFIX] [--json]
okay doctor [--json]
okay note <text...> [--tag T]... [--scope S]
okay rename <name...>
okay version | help

okay repo add <id> <path> [--kind git|dir] [--url U] [--default-branch B]
okay repo list [--json]
okay repo remove <id>

okay worktree add <repo> <branch> [--id ID] [--path P] [--purpose T] [--base REF] [--git]
okay worktree list [--json]
okay worktree remove <id> [--git] [--force]
okay worktree retarget <id> <branch>

okay task open <title...> [--id ID] [--worktree W] [--parent T]
okay task close <id> [--outcome TEXT]
okay task list [--json]
okay task claim <id> [--agent A] [--force] [--next T]
okay task heartbeat <id> [--agent A] [--progress T] [--next T]
okay task release <id> [--reason T]
okay task brief <id>                               project context + task + task context
okay task context <id> [show|set <text...>|--file PATH|history|diff]

okay state [get] [<key>...] [--json] [--at SEQ]
okay state update <json-merge-patch> | --file PATH
okay state reset
okay state history

okay session start <agent> [--id ID] [--task T]
okay session end <id> [--summary TEXT]
okay focus [<id> | --new <title...> | --clear] [--session S] [--id ID]

okay doc new <kind> <title...> [--id ID]
okay doc list [--kind K] [--status S] [--json]
okay doc show <id> [--at SEQ] [--json]
okay doc history <id> [--json]
okay doc diff <id> [--from SEQ] [--to SEQ]
okay doc sync [--check]
okay doc render [<id>]
okay doc close <id> [--outcome TEXT] [--no-lists]
okay doc reopen <id> [--no-lists]
okay doc archive <id>

okay backlog [list] [--json]
okay backlog add <doc-id> [--note TEXT]
okay backlog done|undo <doc-id>
okay backlog remove <doc-id>
okay sprint [list] [--json]
okay sprint add <doc-id> [--note TEXT]
okay sprint done|undo <doc-id>
okay sprint remove <doc-id>

okay context [show] [--at SEQ] [--json]
okay context set <text...> | --file PATH
okay context history [--json]
okay context diff [--from SEQ] [--to SEQ]
okay chat new --id <session> [--title T]
okay chat list [--json]
okay chat show <id> [--at SEQ] [--json]
okay chat append <id> <text...>

okay snapshot [show]
okay snapshot capture
okay snapshot clear

okay schema [--write]

okay history merge <journal|project> [--dry-run]
okay merge-driver journal|view %O %A %B %P         (called by git; set up by install)
okay watch [--interval MS] [--once]

okay export --to <file>
okay import <file> [--root DIR]


okay install [--root DIR] [--launcher] [--bin PATH] [--global] [--legacy-dir] [--plugins] [--log-prompts] [--no-hooks] [--no-mcp]
okay hook session-start|stop|session-end|prompt     (stdin: the hook's JSON)
okay mcp                                            (MCP over stdio)
okay commit [--message M]                           (commit .okay/project/ only)
```

`--agent` defaults to the actor.

Global options: `--root DIR`, `--actor NAME`, `--json` (where supported).
Exit code `0` on success, `1` on any error (message on stderr) and on a dirty
`doctor` or `doc sync --check`.

## 12. Agent protocol

The `okay` CLI is the only writer. An agent should:

1. Find the project: `okay status --json` (or look for
   `.okay/project/journal.jsonl` upward).
2. Read `okay context` - the compact current state - and
   `okay log --limit 30` to recover context after a fresh start, plus
   `okay doc list` for the open issues, sprint and specs.
3. Start (or continue) your session log: `okay chat new --id <session>` and
   `okay chat append <session> "<what happened>"` as you work.
4. Open a task before starting work: `okay task open "<what>" --worktree <wt>`.
5. Use a worktree for isolated work:
   `okay worktree add <repo> <branch> --git --base <main>`.
6. Record decisions, not chatter: `okay note "<decision>" --tag design`.
7. Update documents in markdown, then `okay doc sync`; close the issue with
   `okay doc close <id> --outcome "<result>"`.
8. Close the task with the outcome: `okay task close <id> --outcome "<result>"`.
9. End the session by rewriting `okay context set ...` to the new correct
   state.

With several agents, claim a task before working on it
(`okay task claim <id>`), heartbeat while working, and release or close it.
Work each task from `okay task brief <id>` and rewrite its task context
(`okay task context <id> set`) before stopping (§7, Task contexts); in Claude
Code, delegate it to the `okay-task` subagent.
Keep facts that must survive a lost conversation in `okay state`.

Never edit `journal.jsonl` by hand. If `okay` is not installed, read the
journal read-only and do not append.

### Agent integration

`okay install` wires a project so the protocol does not depend on memory:

- **Global mode** (the default when an `okay` is on PATH): hooks run
  `okay hook <name> || true`, the MCP entry is `okay mcp`, and the skills are the
  global ones in `~/.claude/skills`; the project holds no binary, no launcher and
  no copy of the skills. Reinstalling in global mode removes a launcher and skill
  files that okay wrote earlier (the launcher only when byte-identical, a skill only when its frontmatter names it `okay-project`/`okay-context`).
- **Launcher mode** (`--launcher`, `--bin PATH`, or no `okay` on PATH; used by
  okay-project itself): the committed launcher `<dir>/bin/okay` runs the first
  `okay` on PATH (other than itself), else `<dir>/bin/okay-local`. With
  `--bin PATH` the given binary is copied to `okay-local`. Without any binary
  the launcher exits 0 for `hook` and 127 otherwise. Hooks and MCP call the
  launcher, and the skills are written to `.claude/skills/`.
- `--global --bin PATH` copies the binary to `~/.local/bin/okay` and the skills
  to `~/.claude/skills`. `install.sh` wires the project in global mode when an
  `okay` is on PATH; otherwise it fetches the binary and installs it
  project-locally (launcher mode); `install.sh --global` installs the binary
  globally first.
- **Slash command.** `/focus` (from `commands/focus.md`, embedded) is written
  to `.claude/commands/` or `~/.claude/commands/` like the subagent.
- **Subagent.** `okay-task` is written to `.claude/agents/` (launcher mode) or
  `~/.claude/agents/` (global mode; a project copy is removed).
- **Merge drivers.** Every install writes `<dir>/.gitattributes` and, in a
  git repo, the `okay-journal`/`okay-view` drivers in `.git/config` (§4,
  Merging in git), calling `okay` or the launcher.
- **Skills.** `okay-project` and `okay-context` are embedded in the binary
  (`Skills.scala`, generated from `skills/` by `scripts/embed-skills.sh`), so
  they always match the binary that installs them.
- **Hooks.** `.claude/settings.json` gets SessionStart, Stop and SessionEnd
  hooks that call the launcher, plus `env.OKAY_ACTOR=agent:claude` when unset.
  Other settings and hooks are kept; okay's own entries are replaced, so
  reinstalling is idempotent. UserPromptSubmit runs `hook prompt` (the focus
  reminder); `--log-prompts` makes it `hook prompt --log`.
  - `session-start` records `session.start` with id `cc-<first 8 alphanumerics
    of the harness session id>` (once), opens the chat of the same id, writes
    `OKAY_SESSION`/`OKAY_ACTOR` to `$CLAUDE_ENV_FILE`, and prints a briefing:
    context, sprint, claims, facts, open bugs.
  - `session-start` first commits any `.okay/project/` changes left by an
    earlier session that ended without its hook.
  - `stop` runs `doc sync`; when the session has events after its last context
    update (ignoring its own session and chat events) it returns
    `{"decision":"block"}` asking for a context rewrite, at most once per 10
    such events. The request itself is appended to the session chat
    (`okay: asked for a context rewrite ...`), so the hook keeps no state outside
    the journal. Never when `stop_hook_active`.
  - `session-end` records `session.end`, captures the snapshot and commits
    `.okay/project/`.
  - Commits use `git commit -- <metadata dir>`: other staged work is left alone;
    nothing is committed during a merge, rebase, cherry-pick or revert; a
    refusing pre-commit hook leaves the index as it was. `OKAY_NO_COMMIT=1`
    turns hook commits off. Nothing is pushed.
  - `prompt` prints the focus reminder when the session is focused and, with
    `--log`, appends the user's prompt to the session chat with `doc.append`.
  - A hook outside a project does nothing; a hook error goes to stderr with
    exit code 0.
- **MCP.** `.mcp.json` gets server `okay` (`okay mcp`). Tools: `status`,
  `context_get`, `context_set`, `log`, `doctor`, `state_get`, `state_update`,
  `state_reset`, `task_list`, `task_open`, `task_close`, `task_claim`,
  `task_heartbeat`, `task_release`, `task_brief`, `task_context_get`,
  `task_context_set`, `focus`, `note`, `doc_list`, `doc_show`, `doc_new`,
  `doc_close`, `doc_sync`, `backlog`, `sprint`, `chat_append`. Each call runs the
  matching CLI command, so writes are the same validated appends.
- **Instructions.** A block between `<!-- okay-project:begin -->` and
  `<!-- okay-project:end -->` is written to `AGENTS.md` (or `CLAUDE.md` when
  only that exists) and replaced on reinstall.
- **Process skills.** `--plugins` adds `sergey-scherbina/agent-plugins` at
  `.agents/plugins` (a submodule in a git repo, a clone otherwise). Their
  artefacts map onto okay: scrumban boards -> backlog/sprint, `BUGS.md` -> `bug`
  documents, claim files -> task claims, `okay state` is the only fact store
  (rozum's `state.*` and the `okay-state` MCP were retired on 2026-12-15),
  spec-dev specs -> `spec` documents.

## 13. Extensibility and versioning

- New event types are additive in principle. v0.11 folds strictly, so a reader
  must be upgraded before a writer starts emitting new types.
- `data` objects may gain optional fields; readers ignore unknown fields.
- There is no schema-version field yet; `project.init` anchors the history.
  A future `project.schema` event will pin the format version.
- History is per project. `okay history merge` combines a forked journal by
  rebuilding `seq`/`prev` (the original file is backed up first).

## 14. MVP limits, roadmap

Not in v0.11: undo, remote sync, worktree auto-discovery, a built-in editor,
automatic snapshot refresh, and non-polling file watching.

Roadmap: `export`/`import`, merging more than two journals at once, git hooks
that append automatically, an `undo` command, and remote sync.
