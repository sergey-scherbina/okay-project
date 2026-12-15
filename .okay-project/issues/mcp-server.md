---
id: mcp-server
kind: issue
title: MCP server
status: closed
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:49:05Z
outcome: done in v0.11
---

# MCP server

Agents without a shell, or that prefer tools, get the same operations over MCP.

## Acceptance

- `okay mcp` speaks MCP over stdio (JSON-RPC, hand-written JSON).
- Tools: status, context get/set, state get/update/reset, task open/close/claim/heartbeat/release, note, doc list/show, backlog, sprint, chat append.
- `okay install` registers it in `.mcp.json`.
- Every write goes through the same validated append as the CLI.
