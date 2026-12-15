---
id: task-contexts
kind: issue
title: Task contexts and the okay-task subagent
status: closed
created: 2026-12-15T21:12:57Z
updated: 2026-12-15T21:12:57Z
outcome: done in v0.14
---

# Task contexts and the okay-task subagent

Operator 2026-12-15: every task gets one more context; a subagent is started with the shared context plus the task context and updates the task context.

## Done (v0.14)

- Doc kind `task-context` (`contexts/<task>.md`, id `context-<task>`), created by `task open`, `doc new issue|bug`; `task context <id> set` creates a missing one.
- `okay task brief <id>`: project context + task (status, claim, issue/bug body) + task context. `okay task context <id> show|set|history|diff`.
- `task claim` on an open issue/bug opens the task of the same id; `doc close` of it closes the task; closing either closes the task context.
- Subagent `okay-task` (`agents/okay-task.md`, embedded, installed to `.claude/agents` or `~/.claude/agents`): brief, claim, heartbeat, rewrite the task context, close; never rewrites the project context.
- MCP `task_brief`, `task_context_get`, `task_context_set`; AGENTS block and the SessionStart briefing tell the main agent to delegate each task.
