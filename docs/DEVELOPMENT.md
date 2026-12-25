# FrankenTile Development Guide

Agent-first engineering specification for **FrankenTile** (`net.hordeslop.frankentile`). All KMP, Compose Multiplatform, Gradle, and iOS project files live under [`frankentile/`](../frankentile/).

## Project Goals & Scope

- **Goal**: Build a 100% client-side, open-source tiled image upscaler for [AI Horde](https://aihorde.net) across **Android, iOS *(best-effort)*, Desktop (JVM), and Web (Wasm)**.
- **Non-goals (permanently out of scope)**: Backend proxies, cloud sync, accounts, telemetry, analytics.
- **Deferred to v2**: Multi-image batch queues, ControlNet Tile conditioning.
- **Licensing**: Dual-licensed **Apache-2.0 OR Unlicense**. Every `.kt`, `.kts`, and `.swift` file under `frankentile/` must begin with `// SPDX-License-Identifier: Apache-2.0 OR Unlicense` (enforced by `checkLicenseHeaders`).

## Agent & Engineering Instructions

1. **Prioritize**: Code reuse and deduplication, maintainability, reliability, accessibility, ergonomics, and platform best practices.
2. **Everything user-configurable**: Concurrency cap, min/max polling intervals, automatic retry count (`0–5`), upload format/quality, transparent-RGB stripping, tile size, overlap, feather curve/width, edge padding, color matching mode/clamp, seed mode, worker flags, theme, keep-screen-awake, export format/quality, custom Horde URL.
3. **Testing rules**:
   - Write **functional workflow tests** (e.g., slice → strip-alpha → pad → blend → stitch, `MockEngine` Horde client/retry/rate-limit flows, job Pause/Cancel/resume lifecycle), not only isolated method unit tests.
   - **Never** write unnecessary tests, placeholder tests for unimplemented stubs, or tests checking removed functionality (if a function is removed, do **not** write a test asserting it was removed).
   - Share fakes/fixtures through `:core-testing` (keep `:core-testing` acyclic).
4. **Zero-bloat & adaptive UI rules**:
   - Use **only** `calf-ui` and `calf-file-picker`. **Do not** add `calf-navigation` — navigation lives in `commonMain` Compose for best-effort iOS reliability.
   - Manual Wasm-safe `AppContainer` DI in `:ui-shell` (no Koin/Hilt).
   - Native-first ergonomics per platform: Material You + `ACTION_SEND` + `dataSync` foreground notification on Android; best-effort `PhotosPicker`/share sheet on iOS; remembered window bounds + native dialogs + portable JAR/zip + release-tag `jpackage` installers on Desktop; manifest-only PWA (no asset-caching service worker) + `showSaveFilePicker`/Blob fallback + `prefers-color-scheme` sync on Wasm.
5. **AI Horde v2 invariants (verified against live `swagger.json`, `Haidra-Org/ai-horde` source, and `dry_run`)**:
   - Send `Client-Agent: FrankenTile:<version>:https://github.com/horndogcop/frankentile` and mask `apikey` in logs.
   - Default anonymous key is `0000000000`; validate custom URLs (`https://`, allowing `http://localhost`/`127.0.0.1` for dev).
   - **Raw base64 ONLY** in `source_image` (no `data:image/...;base64,` prefix) for both Alchemist and `i2i`. Accepts `WebP`, `PNG`, and `JPEG`.
   - Server re-encodes all uploaded source images to **R2 WebP `quality=50`**. Default **strip RGB where `alpha == 0`** to **ON** to avoid lossy color bleed.
   - **Alchemist** (`/interrogate/async`): model/operation goes directly in `forms[i].name`; server caps at `3072×3072` px, `255` `512×512` tiles, and `concurrency × 10` waiting interrogations; 20-minute async TTL; `DELETE` returns partial results.
   - **`i2i`** (`/generate/async`): max `2048×2048` input per tile; max `4096×4096` output per request after inline `post_processing` upscalers; resize locally before upload.
   - **Rate limits & multi-UI safety**: `X-RateLimit-Reset` is **Unix epoch seconds**, `Retry-After` is **delta seconds** (present even on `200 OK`). Layer **user-capped concurrency and polling intervals** on top of header-driven pacing so simultaneous external AI Horde UIs stay safe.
   - **`find_user`**: supports `X-Fields: kudos,concurrency,active_generations`. `active_generations` returns directly owned requests only (shared keys expose aggregate counts only via `/sharedkeys/{id}`).
   - **Distinct job controls**: **Pause** stops new submits and leaves in-flight Horde tasks alive; **Cancel** stops new submits and sends `DELETE` on active tasks (capturing partial results).
6. **Git & workflow rules**:
   - Sequential, atomic commits — one discrete feature or fix per commit.
   - Every commit message must be self-aware and explain trade-offs/caveats.
   - Every bugfix commit **must** explicitly blame the AI that introduced the mistake.
   - Keep `docs/NOTES.md` updated when API behavior or platform constraints change.
   - Verify Mermaid syntax with `mmdc` whenever editing diagrams in this file.

## Repository Layout

- `README.md`, `LICENSE-APACHE`, `LICENSE-UNLICENSE`, `NOTICE`, `.editorconfig`, `.gitignore` — root essentials
- `.github/` — GitHub Actions CI (`ci.yml`) and grouped weekly Dependabot (`dependabot.yml`)
- `docs/` — `DEVELOPMENT.md`, `CONTRIBUTING.md`, `NOTES.md`
- `frankentile/` — complete Gradle / KMP / Compose Multiplatform project root

## Architecture

Unidirectional dependency graph (pure domain, imaging, API, persistence, and orchestration modules stay Compose-free):

```mermaid
flowchart TB
  subgraph Apps["Platform Entry Points"]
    AND[":app-android"]
    DSK[":app-desktop"]
    WSM[":app-wasm"]
    IOS[":composeApp + iosApp/"]
  end

  subgraph UI["Compose Multiplatform UI"]
    SHL[":ui-shell<br/>(AppContainer + commonMain Nav + calf-file-picker)"]
    FED[":feature-editor"]
    FHI[":feature-history"]
    FST[":feature-settings"]
    UDS[":ui-design-system<br/>(tokens + Res.string + calf-ui)"]
  end

  subgraph Core["Pure KMP Core"]
    ORC[":core-orchestrator"]
    IMG[":core-imaging"]
    HRD[":core-horde"]
    PRS[":core-persistence"]
    PLT[":core-platform<br/>(expect/actual + EXIF codec)"]
    MOD[":core-model<br/>(pure leaf, no coroutines)"]
  end

  subgraph Support["Build & Test Support"]
    BLD[":build-logic"]
    TST[":core-testing<br/>(test-only fakes & fixtures)"]
  end

  AND --> SHL
  DSK --> SHL
  WSM --> SHL
  IOS --> SHL

  SHL --> FED
  SHL --> FHI
  SHL --> FST
  SHL --> UDS
  SHL --> ORC

  FED --> UDS
  FED --> ORC
  FED --> IMG
  FHI --> UDS
  FHI --> ORC
  FHI --> PRS
  FST --> UDS
  FST --> PRS
  FST --> HRD
  FST --> PLT

  ORC --> IMG
  ORC --> HRD
  ORC --> PRS
  ORC --> PLT
  ORC --> MOD

  IMG --> PLT
  IMG --> MOD
  PRS --> PLT
  PRS --> MOD
  HRD --> MOD
  PLT --> MOD

  TST -. test only .-> MOD
  TST -. test only .-> PLT
  TST -. test only .-> HRD
  TST -. test only .-> PRS
  BLD -. convention plugins .-> Core
```

## Tiling, Upscale & Stitching Pipeline

EXIF normalization runs **solely** in `:core-platform` before slicing. All pixel math in `:core-imaging` operates on `ByteArray` RGBA with premultiplied-alpha feathering and source-anchored linear-RGB color matching:

```mermaid
flowchart LR
  IN["Source Image<br/>(Native EXIF Norm)"] --> STRIP["Strip RGB where α = 0<br/>(Default ON)"]
  STRIP --> SLICE["Slice + Overlap + Pad<br/>(Mirror / Clamp / Zero)"]
  SLICE --> MODE{"Upscale Mode"}
  MODE -->|"Alchemist (2×/4×)"| ALC["POST /interrogate/async<br/>direct forms[i].name<br/>raw b64 · ≤3072² · ≤255 tiles"]
  MODE -->|"i2i (+ optional upscaler)"| I2I["Pre-resize locally<br/>POST /generate/async<br/>raw b64 · ≤2048² in · ≤4096² out"]
  ALC --> DL["Immediate R2 / b64<br/>Save to BlobStorage"]
  I2I --> DL
  DL --> MATCH["Crop + Source-Anchored<br/>Linear-RGB Match"]
  MATCH --> BLEND["Premult-α Feather Mask<br/>Cosine / Smoothstep / Linear"]
  BLEND --> STITCH["StreamingStitcher<br/>(Row-band RGBA accum.)"]
  STITCH --> OUT["Export: Match / WebP / PNG / JPEG<br/>+ Seam Heatmap & Wipe Loupe"]
```

## Tile Execution Lifecycle

```mermaid
stateDiagram-v2
  [*] --> Queued
  Queued --> Submitting: semaphore + X-RateLimit pacer
  Submitting --> Pending: 202 task id
  Submitting --> Queued: retryable 5xx / network (≤ autoRetryCount)
  Submitting --> Failed: terminal error / retries exhausted
  Pending --> Downloading: done == true
  Pending --> Pending: poll (capped + Retry-After)
  Pending --> Paused: Pause (keeps Horde task alive)
  Paused --> Pending: Resume + find_user reconcile
  Pending --> Cancelled: Cancel (DELETE, keep partial)
  Downloading --> Completed: saved to BlobStorage
  Completed --> Blended: StreamingStitcher row-band pass
  Failed --> Queued: Retry Tile (optional TileOverride)
  Blended --> [*]
  Cancelled --> [*]
```

## Toolchain Baseline

- Gradle `9.9.4` · AGP `9.5.3` (`compileSdk = 37.1`, `minSdk = 24`)
- Kotlin `2.5.0` · JDK 25 build daemon targeting `jvmTarget = 17` (`zulu` in CI)
- Compose Multiplatform `1.13.0` · Calf `1.0.0` (`calf-ui` + `calf-file-picker` only)
- Ktor `3.6.3` · `kotlinx.coroutines` `1.11.0` · `kotlinx.serialization` `1.13.0` · `kotlinx.datetime` `0.9.1`
- JetBrains `androidx.lifecycle` `2.11.0` · `androidx.activity:activity-compose` `1.13.1` · `androidx.core:core-ktx` `1.20.0`

## Running Checks

Run Gradle from inside `frankentile/`:

```sh
cd frankentile
gradle --configuration-cache checkLicenseHeaders :core-model:jvmTest :core-platform:jvmTest :core-imaging:jvmTest :core-horde:jvmTest :core-persistence:jvmTest :core-orchestrator:jvmTest :app-desktop:compileKotlin
gradle --configuration-cache :app-android:assembleDebug :app-android:lintDebug
gradle --configuration-cache :app-wasm:wasmJsBrowserDistribution
gradle --configuration-cache :composeApp:compileKotlinIosSimulatorArm64 # macOS only, best-effort
```

## Current Stage

**Stage 6 — Hardening, Packaging & First Prerelease.** Implementation stages:

1. **Stage 1**: Scaffold, dual license, docs, CI, and compiling stubs *(no placeholder tests)*.
2. **Stage 2**: `:core-model` invariants, `:core-imaging` math/stitcher/heatmap/synthetic sample + functional pipeline tests.
3. **Stage 3**: `:core-horde` Ktor v2 client, `:core-persistence` atomic repos/cache + `MockEngine` functional protocol tests.
4. **Stage 4**: `:core-platform` native `expect`/`actual` bridges across Android, iOS *(best-effort)*, Desktop, and Wasm.
5. **Stage 5**: `:core-orchestrator` + Compose UI features/shell (Adaptive / Top Tabs / Bottom Bar / Menu-Driven layouts & API key validation) + functional job-lifecycle tests.
6. **Stage 6**: Row-band stress verification, Wasm PWA/bundle polish, Android R8 release verification, Desktop portable JAR/deb/msi packaging, and GitHub prerelease workflow.
