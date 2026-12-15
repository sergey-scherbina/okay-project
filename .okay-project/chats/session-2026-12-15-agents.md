---
id: session-2026-12-15-agents
kind: chat
title: v0.11: install, hooks, state, claims, mcp, publish
status: open
created: 2026-12-15T06:37:51Z
updated: 2026-12-15T06:50:41Z
---

Found and fixed: doc sync applied edits to archived docs (check skipped them, apply did not); the archived 'sprint' shares sprint.md with sprint-2, so sync failed.

Surveyed the neighbouring systems: agent-plugins skills (scrumban, bugs, multi-agent, task-state, policy, spec-dev), rozum state.*, okay-state MCP. Decision: copy into okay what is state (claims, fact store, bug docs); connect what is discipline (agent-plugins submodule).

Implemented v0.11: task.claim/heartbeat/release, state.patch/reset (RFC 7396), doc.append, bug docs, okay install (launcher + local fallback + embedded skills + hooks + .mcp.json + AGENTS block + --plugins), okay hook session-start|stop|session-end|prompt, okay mcp. 121 tests; native smoke test in a temp git repo passed.

Published github.com/sergey-scherbina/okay-project (public) with release v0.11.0 (okay-darwin-arm64). install.sh verified end to end from GitHub: no global okay -> local copy; global okay -> used as is.
