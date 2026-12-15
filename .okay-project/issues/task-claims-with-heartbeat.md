---
id: task-claims-with-heartbeat
kind: issue
title: Task claims with heartbeat
status: closed
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:49:05Z
outcome: done in v0.11
---

# Task claims with heartbeat

From the multi-agent protocol: claim, heartbeat, release, stale detection - as events instead of claim files.

## Acceptance

- `okay task claim|heartbeat|release <id>`; events `task.claim`, `task.heartbeat`, `task.release`.
- A live claim by another agent is refused unless `--force`; a claim is stale after 45 minutes without heartbeat.
- `status` and `task list` show claims and staleness; closing a task releases it.
