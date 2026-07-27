# Contributing

## Workflow

1. Select one task from `HuaweiDB-Prioritized-Task-Backlog.md` and verify its dependencies.
2. Read `HuaweiDB-Codex-Engineering-and-Behavior-Standards.md` before editing code.
3. Keep each change scoped to one task or an independently reversible subtask.
4. Update code, contracts, tests, migrations, configuration examples, and documentation together.
5. Run `scripts/verify.ps1` and the relevant dependency/security audit before review.

## Pull Request Description

```text
Task: HDB-xxx
Scope: changed modules and intentionally unchanged boundaries
Design: contracts, authorization/data flow, compatibility, and migrations
Security: controls, threats, and failure behavior
Tests: commands and results; explain anything not run
Rollback: code, migration, and configuration rollback steps
Review: requested domain and security review points
```

## Commit Rules

- Do not commit credentials, real customer data, local `.env` files, or `.tools` artifacts.
- Do not bypass identity/PDP, Query IR, AST Policy, or Query Proxy boundaries.
- Do not combine unrelated refactors with a feature or security fix.
- Do not suppress Java warnings or weaken tests/static analysis to make CI pass.
