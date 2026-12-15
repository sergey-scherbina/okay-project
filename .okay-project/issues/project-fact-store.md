---
id: project-fact-store
kind: issue
title: Project fact store
status: open
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:37:51Z
---

# Project fact store

From task-state (rozum `state.*`, okay-state MCP): a small JSON object that outlives the conversation, but with history.

## Acceptance

- `okay state [get]`, `okay state update <json-merge-patch>`, `okay state reset`; events `state.patch`, `state.reset`.
- RFC 7396 merge in the fold; a non-object patch is refused.
- Every previous value is recoverable from the journal.
