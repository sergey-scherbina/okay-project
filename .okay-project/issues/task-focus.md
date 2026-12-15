---
id: task-focus
kind: issue
title: Interactive focus on a task
status: closed
created: 2026-12-15T21:28:41Z
updated: 2026-12-15T21:28:42Z
outcome: done in v0.15
---

# Interactive focus on a task

Operator 2026-12-15: a task context can be created interactively by first focusing on the task; work then goes on as usual (prompts and answers) but changes the task context, not the project context.

## Done (v0.15)

- Event `session.focus` (session, optional task) sets/clears the session's task.
- `okay focus <id> | --new <title> | --clear` (session from `--session` or `$OKAY_SESSION`): opens the task of an issue/bug, creates the task context, claims, prints the brief.
- Hooks: Stop asks for the task context while focused (events since the focus); the prompt hook (now always installed, `--log` for prompt logging) reminds of the focus; the SessionStart briefing shows it.
- `/focus` slash command (`commands/focus.md`, embedded, installed); MCP tool `focus`.
