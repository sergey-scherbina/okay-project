# okay-project

**A project is its history.**

`okay-project` records a project's history in an append-only journal and
derives the current state from it: repositories, every worktree, markdown
documents (backlog, sprint, issues, specs), tasks, agent sessions and notes.
One CLI, one text format, usable by humans, editors and any AI agent.

```
.okay/project/journal.jsonl   # the history: one JSON event per line
state = fold(history)         # current state is always derived, never edited
.okay/project/*.md            # backlog, sprint, issues/, specs/ - views of it
```

Written in Scala 3 and compiled to Scala Native: a single small binary with no
runtime dependencies.

## Install

```bash
# wire the current project (uses a global okay if there is one,
# otherwise installs a project-local copy under .okay/project/bin/)
curl -fsSL https://raw.githubusercontent.com/sergey-scherbina/okay-project/main/install.sh | sh

# options: --global (binary to ~/.local/bin, skills to ~/.claude/skills),
#          --plugins (connect sergey-scherbina/agent-plugins), a project dir
curl -fsSL https://raw.githubusercontent.com/sergey-scherbina/okay-project/main/install.sh | sh -s -- --plugins ~/work/my-project
```

The release ships a macOS arm64 binary; elsewhere `install.sh` builds from
source (needs scala-cli and clang).

## Build

Requires [scala-cli](https://scala-cli.virtuslab.org) and clang.

```bash
# fast JVM build for development
scala-cli run . -- help

# tests
scala-cli test .

# the real thing: a native binary named ./okay
scala-cli --power package . --platform scala-native --native-mode release-fast -o okay --force
```

## Quick start

```bash
mkdir my-project && cd my-project
okay init --name my-project

okay repo add api ./api --default-branch main
okay worktree add api feature/login --git --base main
okay task open "Implement login" --worktree api-feature-login
okay note "chose append-only JSONL for the journal" --tag design

okay doc new sprint "Sprint 1: auth"
okay doc new issue "Login redirect loop"
okay doc new spec "Auth model"
okay doc new backlog "Backlog"

okay task claim implement-login --next "write the test"
okay task brief implement-login          # project context + task + its own context
okay task context implement-login set "Done: test. Next: handler."
okay focus implement-login               # this session now works on the task (/focus in Claude Code)
okay state update '{"step":"tests"}'
okay doc new bug "Crash on empty input"

okay context set "Current state: ..."
okay chat new --id <session>
okay chat append <session> "what happened"

okay status
okay log --limit 10
okay doctor
```

Markdown documents are edited as normal files and reconciled with the history:

```bash
# edit .okay/project/issues/login-redirect-loop.md, then
okay doc sync            # every change becomes an event
okay doc sync --check    # report only, exit 1 if dirty
okay doc show login-redirect-loop --at 12   # the version at event 12
okay doc history login-redirect-loop        # all versions
okay doc diff login-redirect-loop           # unified diff of the last change
okay doc close login-redirect-loop --outcome "fixed"
```

`worktree add` only records by default; add `--git` to also create the real git
worktree. `status --json` is the machine-readable form for agents.

## What lives in the history

- **repositories** of a workspace (a single repo is the `N = 1` case),
- **worktrees** of every repository,
- **markdown documents**: backlog, sprint, issues and specs (every version of
  their body),
- **the working context**: one compact canonical `context.md` plus raw
  per-session chat logs,
- **tasks** (open/closed, with an outcome),
- **agent sessions**,
- **notes** (decisions, context),
- and the project's own identity.

Any new event type is a new line; old lines are never changed.

## For AI agents

`okay install` (run by `install.sh`) makes a project agent-ready:

- `.okay/project/` - the project's history and documents (new projects; older
  ones keep `.okay-project/`, and a `git mv` between the two needs nothing else);
- the global `okay` and the global skills (`~/.claude/skills`) by default; with
  `--launcher` instead a committed launcher `<dir>/bin/okay` (global `okay`, else a
  project-local copy) and the skills in `.claude/skills/`;
- Claude Code hooks in `.claude/settings.json`: SessionStart records the session,
  opens its chat log and briefs the agent (context, sprint, claims, facts, bugs);
  Stop imports edited markdown and asks once for a context rewrite when the
  history moved on; SessionEnd closes the session;
- all project state committed: `.okay/project/` (journal, documents, chat logs,
  snapshot) goes into git via `okay commit`, which the session hooks run;
- an MCP server (`okay mcp`, in `.mcp.json`) with the same operations as tools;
- a short protocol block in `AGENTS.md`;
- the `okay-task` subagent: every task has its own context, and the subagent
  starts a task from the project context plus the task context and rewrites the
  task context before it returns;
- the `/focus <task>` command: an interactive session works on one task and
  keeps that task's context, not the project's, up to date.

Coordination features borrowed from other systems live in the history too:
task claims with heartbeats (`okay task claim|heartbeat|release`), a fact store
(`okay state`, RFC 7396 merge patches), and `bug` documents. Process skills
(scrumban, bugs, policy, multi-agent, spec-dev, ...) are connected with
`okay install --plugins`.

## Docs

- [`SPEC.md`](SPEC.md) - the format and the invariants.
- [`AGENTS.md`](AGENTS.md) - how to work on this codebase.
- [`.okay-project/`](.okay-project/) - this project's own history, backlog and sprint
  (okay-project keeps the pre-v0.12 directory name; other projects use `.okay/project/`).
