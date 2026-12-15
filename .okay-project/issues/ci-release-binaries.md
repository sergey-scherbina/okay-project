---
id: ci-release-binaries
kind: issue
title: Release binaries for every platform
status: closed
created: 2026-12-15T07:31:28Z
updated: 2026-12-15T07:31:28Z
outcome: CI builds and attaches 4 binaries
---

# Release binaries for every platform

## Done

- `.github/workflows/ci.yml`: tests on every push and PR; native builds for linux x86_64/arm64 and macOS x86_64/arm64 with a smoke run; on a published release each binary is attached as `okay-<os>-<arch>` (the names `install.sh` downloads).
- v0.13.0 carries all four binaries (run 49487992876).
