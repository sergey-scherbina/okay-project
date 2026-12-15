---
id: install-with-local-fallback
kind: issue
title: Install with local fallback
status: closed
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:49:05Z
outcome: done in v0.11
---

# Install with local fallback

An agent can only follow the protocol if `okay` and its skills are reachable from the project.

## Acceptance

- `install.sh` uses a global `okay` on PATH when there is one; otherwise it installs a project-local copy under `.okay-project/bin/` and uses that.
- `.okay-project/bin/okay` is a launcher: global first, then the local binary; a hook never fails when neither exists.
- `okay install` installs the skills from the same instance (embedded in the binary) into `.claude/skills/` (or `~/.claude/skills` with `--global`).
- Re-running is idempotent.
