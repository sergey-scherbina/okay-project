---
id: json-schema
kind: issue
title: JSON Schema
status: closed
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T22:16:39Z
outcome: Schema.scala as source of truth; okay schema [--write]; schema/journal.schema.json; sample events of all 16 types validated by a mini JSON Schema check in tests
---

# JSON Schema

Publish a JSON Schema for the journal envelope and every event `data` shape, so editors and other languages can validate history.

## Acceptance

- `schema/journal.schema.json` generated from one source of truth.
- A test validates a sample journal against it.
- The spec links to it.
