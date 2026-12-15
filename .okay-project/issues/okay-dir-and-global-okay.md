---
id: okay-dir-and-global-okay
kind: issue
title: Metadata in .okay/project and the global okay
status: closed
created: 2026-12-15T07:14:25Z
updated: 2026-12-15T07:14:26Z
outcome: done in v0.12
---

# Metadata in .okay/project and the global okay

Operator 2026-12-15: in every project except okay-project use the globally installed okay and name the directory `.okay/project` instead of `.okay-project`.

## Done (v0.12)

- New projects use `.okay/project/`; `.okay-project/` is still read (okay-project keeps it; `init --legacy-dir`).
- Stored doc paths starting with either name are relative to the metadata directory (`Journal.docKey`/`docFile`), so `git mv .okay-project .okay/project` needs no event.
- `okay install` global mode (default with an okay on PATH): hooks `okay hook <name> || true`, MCP `okay mcp`, global skills; old launcher and project skill copies removed. `--launcher` keeps the launcher (okay-project).
- Moved: rozum (3954cf5, guard allows `.okay/project/`), okay (ae1d79f8b), okay-mall (c219b6d).
