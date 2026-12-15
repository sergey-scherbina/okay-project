---
description: Focus this session on one task of the okay project; from here on the conversation changes that task's context, not the project context
argument-hint: <task id> | new <title> | off
---

Focus this session on a task of the project tracked with okay: `$ARGUMENTS`

1. Pick the command (use `<metadata dir>/bin/okay` if `okay` is not on PATH):
   - empty: `okay focus` shows the current focus; report it and stop.
   - `off` or `clear`: `okay focus --clear`; say the session is back on the
     project context and stop.
   - an existing task, issue or bug id (check `okay task list` /
     `okay doc list` if unsure): `okay focus <id>`.
   - `new <title>` or a description of new work: `okay focus --new "<title>"`
     (a short title; it creates the task and its context).
2. Read the brief it prints: project context, the task, the task's context.
   Tell the user in two or three lines where the task stands and what is next.
3. Then keep working with the user as usual, prompt by prompt. While focused:
   - the **task context** is what this conversation keeps true: rewrite it
     with `okay task context <id> set --file <path>` after each meaningful
     step and before the session ends (goal, done, next, decisions, open
     questions, files);
   - do not rewrite the project context unless the user asks;
   - record decisions with `okay note`, findings with `okay doc new bug|issue`;
   - `okay task heartbeat <id> --progress "..."` while the work goes on.
