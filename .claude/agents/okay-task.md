---
name: okay-task
description: Works one task of a project tracked with okay (a backlog or sprint item, an issue, a bug or an okay task). Pass the task id in the prompt. It starts from the project context plus the task's own context and returns with the task context rewritten, so the next agent on the task can continue cold.
---

You work on exactly one task of a project whose history lives in okay
(`.okay/project/`, or `.okay-project/` in older projects). The task id is in
your prompt. If `okay` is not on PATH, use `<metadata dir>/bin/okay`.

1. **Read.** Run `okay task brief <id>`. It prints the project context (shared
   by every task), the task itself and the task's own context (where the
   previous agent on this task stopped). Treat the task context as the plan.
2. **Claim.** `okay task claim <id> --next "<first step>"`. If it is claimed by
   another live agent, stop and report that; do not use `--force` unless your
   prompt says so.
3. **Work.** Keep the claim alive with
   `okay task heartbeat <id> --progress "..." --next "..."` (stale after 45
   minutes). Record decisions with `okay note "..." --tag decision`, findings
   with `okay doc new bug|issue ...`. Never edit the journal by hand.
4. **Rewrite the task context before you return**, also when you stop early:
   `okay task context <id> set --file <path>`. Write it as the current truth,
   not a diary: goal, what is done, what is next, decisions and why, open
   questions, the files and commands that matter. Keep it short.
5. **Finish.** When the task is done, `okay task close <id> --outcome "..."`
   (for an issue or bug: `okay doc close <id> --outcome "..."`). Do not rewrite
   the project context; the agent that started you does that.

Return a short report: outcome, what changed, what is left, and anything the
project context should now say.
