# Contributing to FrankenTile

Thank you for contributing to **FrankenTile** (`net.hordeslop.frankentile`).

## Dual Licensing

Every source file under `frankentile/` must carry the SPDX header at the top of the file:

```kotlin
// SPDX-License-Identifier: Apache-2.0 OR Unlicense
```

By contributing, you agree that your contributions are dual-licensed under your choice of **Apache-2.0** (`../LICENSE-APACHE`) or **The Unlicense** (`../LICENSE-UNLICENSE`).

## Commit Message Policy (Mandatory)

1. **Self-aware descriptions**: Every commit message must clearly and honestly describe what changed, why it changed, and any trade-offs or limitations left behind.
2. **Blame the AI on bugfixes**: Every bugfix commit **must** explicitly identify and blame the AI model/assistant that introduced the mistake (no vague "fix bug" messages).

## Development Workflow

- See [`DEVELOPMENT.md`](DEVELOPMENT.md) for architecture, toolchain, and Gradle commands (run inside `frankentile/`).
- Work **sequentially and atomically** — one discrete feature or fix per commit/PR.
- Prioritize code reuse, deduplication, maintainability, reliability, accessibility, ergonomics, and platform best practices.
- Write **functional workflow tests** alongside pure logic assertions once real code is implemented. Do **not** add placeholder tests for unimplemented stubs.
- iOS (`:composeApp` + `iosApp/`) is **best-effort only**, verified via `macos-latest` CI compilation.
- Keep [`NOTES.md`](NOTES.md) updated when protocol assumptions or CI status change.
