---
id: agent-session-hooks
kind: issue
title: Agent session hooks
status: closed
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:49:05Z
outcome: done in v0.11
---

# Agent session hooks

Nothing makes an agent follow the session protocol. Claude Code hooks can.

## Acceptance

- `okay install` merges hooks into `.claude/settings.json` without touching other settings.
- SessionStart: records `session.start`, opens the chat log and prints context, sprint, state and claims as additional context.
- Stop: imports dirty markdown; asks once to rewrite the context when the session changed history but not the context.
- SessionEnd: records `session.end`.
- A hook never blocks or fails the agent when `okay` is missing or errors.
