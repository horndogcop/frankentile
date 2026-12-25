# FrankenTile

**FrankenTile** (`net.hordeslop.frankentile`) is a 100% client-side, open-source Kotlin Multiplatform (KMP) + Compose Multiplatform tiled image upscaler for [AI Horde](https://aihorde.net).

It breaks large images into overlapping tiles, sends them directly to AI Horde using **Alchemist** or **img2img (`i2i`)**, and seamlessly stitches results back together with premultiplied-alpha feathered overlap blending and source-anchored linear-RGB color matching across **Android, iOS *(best-effort)*, Desktop (JVM), and Web (Wasm)**.

- Zero backend servers, zero telemetry.
- Dual-licensed under your choice of **Apache-2.0** or **Unlicense**.
- Web target (GitHub Pages): `https://horndogcop.github.io/frankentile/`
- Source: `https://github.com/horndogcop/frankentile`

## Architecture

- `:build-logic` — Gradle convention plugins & SPDX license header verification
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

- Gradle `9.9.4` · AGP `9.5.3` (`compileSdk = 37`, `minSdk = 24`)
- Kotlin `2.5.0` · JDK 25 build daemon targeting `jvmTarget = 17`
- Compose Multiplatform `1.13.0` · Calf `1.0.0` (`calf-ui` + `calf-file-picker` only)
- Ktor `3.6.3` · `kotlinx.coroutines` `1.11.0` · `kotlinx.serialization` `1.12.0` · `kotlinx.datetime` `0.9.0`

## Current Stage

**Stage 1 — Scaffold, Dual License, Notes, CI & Compilable Stubs.** Implementation lands sequentially in Stages 2–6. No placeholder tests are written for unimplemented stubs.

## License

Dual-licensed under [Apache-2.0](LICENSE-APACHE) OR [Unlicense](LICENSE-UNLICENSE).
