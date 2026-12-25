# FrankenTile Development Guide

All Kotlin Multiplatform, Compose Multiplatform, Gradle, and iOS project files live under [`frankentile/`](../frankentile/) to keep the repository root minimal.

## Repository Layout

- `README.md`, `LICENSE-APACHE`, `LICENSE-UNLICENSE`, `NOTICE`, `.editorconfig`, `.gitignore` — root essentials
- `.github/` — GitHub Actions CI workflow and Dependabot configuration
- `docs/` — `DEVELOPMENT.md`, `CONTRIBUTING.md`, `NOTES.md`
- `frankentile/` — complete Gradle / KMP / Compose Multiplatform project root

## Architecture (`frankentile/`)

- `:build-logic` — Gradle convention plugins & SPDX dual-license header verification (`checkLicenseHeaders`)
- `:core-model` — Pure leaf domain contracts (no coroutines)
- `:core-platform` — `expect`/`actual` bridges (EXIF-normalizing codec, file picker/save/share, clipboard, secure key store, blob storage, background guard, keep-awake)
- `:core-imaging` — Pure-Kotlin `ByteArray` RGBA tiling, padding, transparent-RGB stripping, pre-resize, premultiplied-alpha feathering, source-anchored linear-RGB color matching, streaming row-band stitcher, seam heatmap, synthetic sample
- `:core-horde` — Ktor v2 AI Horde client with `X-RateLimit-*` / `Retry-After` pacing, `dry_run` estimates, `find_user` reconciliation, Alchemist & `i2i`
- `:core-persistence` — Client-side settings, atomic job repository, and cache accounting
- `:core-orchestrator` — Bounded job engine with user-capped concurrency & polling, configurable auto-retry, Pause vs Cancel, and offline re-stitching
- `:core-testing` — Shared fakes, fixtures, and seam-continuity helpers *(test-only)*
- `:ui-design-system` — Adaptive tokens, localization base, and `calf-ui` wrappers
- `:feature-editor`, `:feature-history`, `:feature-settings`, `:ui-shell` — Compose Multiplatform UI & `commonMain` navigation (`calf-file-picker` boundary)
- `:app-android`, `:composeApp` + `iosApp/`, `:app-desktop`, `:app-wasm` — Platform entry points

## Toolchain Baseline

- Gradle `9.9.4` · AGP `9.5.3` (`compileSdk = 37.1`, `minSdk = 24`)
- Kotlin `2.5.0` · JDK 25 build daemon targeting `jvmTarget = 17`
- Compose Multiplatform `1.13.0` · Calf `1.0.0` (`calf-ui` + `calf-file-picker` only)
- Ktor `3.6.3` · `kotlinx.coroutines` `1.11.0` · `kotlinx.serialization` `1.13.0` · `kotlinx.datetime` `0.9.1`
- JetBrains `androidx.lifecycle` `2.11.0` · `androidx.activity:activity-compose` `1.13.1` · `androidx.core:core-ktx` `1.20.0`

## Running Checks

Run Gradle from inside `frankentile/`:

```sh
cd frankentile
gradle --configuration-cache checkLicenseHeaders :core-model:jvmTest :core-imaging:jvmTest :core-horde:jvmTest :core-persistence:jvmTest :core-orchestrator:jvmTest :app-desktop:compileKotlin
gradle --configuration-cache :app-android:assembleDebug :app-android:lintDebug
gradle --configuration-cache :app-wasm:wasmJsBrowserProductionWebpack
gradle --configuration-cache :composeApp:compileKotlinIosSimulatorArm64 # macOS only, best-effort
```

## Current Stage

**Stage 1 — Scaffold, Dual License, Notes, CI & Compilable Stubs.** Implementation lands sequentially in Stages 2–6. No placeholder tests are written for unimplemented stubs.
