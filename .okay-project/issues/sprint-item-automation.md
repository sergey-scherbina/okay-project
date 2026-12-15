---
id: sprint-item-automation
kind: issue
title: Sprint item automation
status: closed
created: 2026-12-14T21:37:07Z
updated: 2026-12-14T22:21:55Z
outcome: doc close/reopen sync the item in active backlog and sprint; separate doc.put events; --no-lists and OKAY_NO_LIST_SYNC=1 disable it
---

# Sprint item automation

Closing an issue (`okay doc close`) should check its item in the active backlog and sprint checklists.

## Acceptance

- One event expresses the close; derived item state follows from the fold, or a second explicit event is appended.
- `okay doc reopen` unchecks it.
- The behaviour is documented and can be disabled.
