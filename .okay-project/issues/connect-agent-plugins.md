---
id: connect-agent-plugins
kind: issue
title: Connect agent-plugins skills
status: closed
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:49:05Z
outcome: done in v0.11
---

# Connect agent-plugins skills

The process skills (scrumban, bugs, policy, multi-agent, spec-dev, ...) live in sergey-scherbina/agent-plugins. Connect rather than copy what is a discipline; copy into okay what is state.

## Acceptance

- `okay install --plugins` adds agent-plugins as a submodule at `.agents/plugins` (or clones it when the project is not a git repo) and links its skills.
- The okay skills explain how each discipline maps onto okay: boards -> backlog/sprint, BUGS.md -> bug docs, claim files -> task claims, state.json -> okay state.
