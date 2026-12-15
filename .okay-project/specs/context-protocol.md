---
id: context-protocol
kind: spec
title: Context protocol
status: open
created: 2026-12-14T21:49:58Z
updated: 2026-12-14T21:49:58Z
---

# Context protocol

Two layers, two jobs:

- `chats/<session>.md` - raw, per-session, append-only: what happened.
- `context.md` - one compact document, rewritten every session: what is true now.

A session starts from the context, logs into its chat as it works, and ends by
rewriting the context to the new correct state. The context is the session's
end result.

Rules: the context is present tense and about a page; detail goes to specs and
is linked; stale statements are deleted, not corrected in place; the chat is
never copied into the context uncompressed.

Commands: `okay context [show|set]`, `okay chat new|list|show|append`,
`okay context show --at <seq>` for old versions. The full procedure is in
`skills/okay-context/SKILL.md`.
