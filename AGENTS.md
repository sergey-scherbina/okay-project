# AGENTS.md

Instructions for any agent working on the okay-project codebase.

## First

Read `SPEC.md`. It is the source of truth for the format and the invariants.
If you change behaviour, change the spec in the same edit.

## Layout

```
project.scala                 scala-cli directives (Scala 3.3.9, munit for tests)
src/main/scala/okayproject/    the CLI and the core
test/okayproject/             munit tests
skills/okay-project/SKILL.md  the agent-facing protocol
```

Core modules: `Json`/`J` (AST, parser, printer), `Model`, `Codec` (JSON of
events and state), `Markdown` (document files: frontmatter + body), `Checklist`
(backlog/sprint items), `Journal` (file, hash chain, locking), `Fold` (replay),
`Sha256`, `Time`, `Util`, `Git`, `Diff`, `Snapshot`, `Schema`, `ListSync`, `Cli`,
`Main`.

## Rules

- The journal is append-only. Never add code that edits or deletes an existing
  journal line. Corrections are new events.
- Markdown document files are views: the body lives in the history. Any change
  to them goes through `doc.put`; never treat a file as the source of truth.
- `Fold` is the single definition of state. Do not compute state anywhere else.
- Validate an event against the folded state *before* appending it
  (`Journal.append`'s `validate` callback runs under the lock).
- Keep the code runnable on Scala Native: no `java.time`, no
  `java.security.MessageDigest`, no JVM-only libraries. When in doubt, use what
  already works in this tree (`Sha256`, `Time`).
- JSON is hand-written on purpose (no dependencies). Keep the printer
  canonical: the hash chain depends on exact rendering.
- Match the surrounding style: Scala 3 significant indentation, small
  functions, no comments that restate the code.

## This repository tracks itself

The project's own history lives in `.okay-project/` and is committed. Work is
planned in its backlog and sprint:

```bash
okay status
okay context
okay backlog
okay sprint
okay doc list --kind issue --status open
```

Start each session by reading the context, keep your raw log in `chats/`, and
end by rewriting the context to the new correct state.

Record decisions and finished issues through the CLI; never edit
`journal.jsonl` by hand.

## Build and test

```bash
scala-cli test .                      # JVM, fast
scala-cli compile .                   # JVM
scala-cli --power package . --platform scala-native --native-mode release-fast -o okay --force
./okay version
```

Before finishing a change: tests green, native build succeeds, and a manual
smoke test in a temp directory with a real git repo (`init`, `repo add`,
`worktree add --git`, `status`, `doctor`).

## Commits

Do not add `Co-Authored-By: Claude ...` trailers.
