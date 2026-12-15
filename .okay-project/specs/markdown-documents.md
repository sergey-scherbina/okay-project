---
id: markdown-documents
kind: spec
title: Markdown documents
status: open
created: 2026-12-14T21:37:07Z
updated: 2026-12-15T07:19:30Z
---

# Markdown documents

Backlog, sprint, issues and specs are markdown files under the metadata directory (`.okay/project/`, or the legacy `.okay-project/`).

- The file is a view; the body of every version is in the history (`doc.put`).
- Frontmatter is tool-owned: `id`, `kind`, `title`, `status`, dates, `outcome`.
- Edit the body in any editor, then `okay doc sync`.
- `okay doc render` rewrites the files from history.
- `okay doc show <id> --at <seq>` shows an old version.
- Backlog and sprint bodies are checklists; `okay backlog` / `okay sprint` add, check and remove items that reference documents.

See `SPEC.md` section 7.
