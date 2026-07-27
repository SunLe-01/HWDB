# HuaweiDB Agent Instructions

Before editing code, read:

1. `HuaweiDB-Prioritized-Task-Backlog.md`
2. `HuaweiDB-Codex-Engineering-and-Behavior-Standards.md`
3. `HuaweiDB-Project-Implementation-Plan.md`

The active task and its acceptance criteria define the allowed change scope. Do not bypass the
identity/PDP, Query IR, AST Policy, or Query Proxy boundaries to make a feature work.

The backend baseline is Java 21, Spring Boot, Spring Modulith, and Maven Wrapper. Run Java commands
through `scripts/mvnw.ps1` so the repository-local JDK 21 is selected when available. The browser
application uses the root pnpm workspace and generated TypeScript contracts.

Use `rg` for literal search. When CodeGraph is initialized, use it for symbol, call-flow, and impact
questions. Preserve unrelated user changes, use `apply_patch` for manual edits, and report every
verification command that was not run or did not pass.
