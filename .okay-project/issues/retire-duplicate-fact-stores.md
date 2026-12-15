---
id: retire-duplicate-fact-stores
kind: issue
title: Retire duplicate fact stores
status: closed
created: 2026-12-15T07:03:59Z
updated: 2026-12-15T07:03:59Z
outcome: done 2026-12-15
---

# Retire duplicate fact stores

Operator 2026-12-15: remove the `okay-state` MCP and rozum `state.*`; use okay-project everywhere.

## Done

- `okay-state` MCP unregistered (user scope) and `~/.local/bin/okay-state-mcp` removed (rebuildable from okay-demo).
- rozum: `state.*` removed from the meeting proxy (6884ce5, release b30264e); live `:8779` restarted without them.
- agent-plugins: `task-state` skill retired (bc9d89c); rozum and okay-project submodules bumped.
- Facts imported into `okay state`: rozum (aa1565f), okay (dae7678a6, both stores), okay-mall main (84c90f0); old files removed.
- `okay` installed globally (`~/.local/bin/okay`, skills in `~/.claude/skills`).
