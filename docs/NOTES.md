# FrankenTile Working Notes

## References

- Repository: `https://github.com/horndogcop/frankentile`
- Wasm Pages target: `https://horndogcop.github.io/frankentile/`

## Verified AI Horde v2 Facts (December 2026)

1. **Rate-limit headers (CORS-exposed via `access-control-expose-headers`)**
   - Verified via live anonymous `dry_run: true` POST to `https://aihorde.net/api/v2/generate/async`:
     - `X-RateLimit-Reset` is **Unix epoch seconds** (e.g., `1798178209`).
     - `Retry-After` is **delta seconds** (e.g., `1`), present even on `200 OK`.
     - `X-RateLimit-Limit` / `X-RateLimit-Remaining` returned `2` / `1` on anonymous `POST`.
     - Response body includes `resolved` + `kudos`.
2. **Alchemist (`POST /api/v2/interrogate/async`) — verified against `Haidra-Org/ai-horde` source**
   - Model/operation name goes directly in `forms[i].name` (`ModelInterrogationFormStable`).
   - `source_image` accepts **raw base64 (no `data:image/...;base64,` prefix)** or public URL via `ensure_source_image_uploaded(..., force_r2=True)`.
   - Server limits: `MAX_SOURCE_IMAGE_PIXELS = 3072 * 3072`, max `255` `512×512` tiles, waiting queue cap `concurrency * 10`.
   - Server re-encodes **all** uploaded source images (URL or base64, Alchemist or `i2i`) to **R2 WebP `quality=50`**.
   - Transparent-pixel RGB stripping is **recommended ON** by default to prevent lossy WebP color bleed at transparent edges.
   - `InterrogationStatus.state` values: `waiting`, `processing`, `done`, `cancelled`, `faulted`, `partial`.
   - Async TTL is **20 minutes**; `DELETE` returns already-completed partial results.
3. **`i2i` (`POST /api/v2/generate/async`)**
   - Max **input** per tile: `2048 × 2048`.
   - Max **output** per request after inline `post_processing` upscalers: `4096 × 4096` (without inline upscaler, output matches input).
   - Accepts raw `WebP`, `PNG`, or `JPEG` base64 (no data-URL prefix).
4. **Account status (`GET /api/v2/find_user`)**
   - Supports `X-Fields` header (e.g., `username,kudos,concurrency,active_generations`).
   - Invalid API keys return `HTTP 404` with `rc = "UserNotFound"` (mapped alongside `InvalidAPIKey` to `InvalidApiKey`).
   - `active_generations` lists **directly owned** requests only; shared-key requests expose aggregate counts only via `GET /api/v2/sharedkeys/{id}`.

## Platform Notes

- **iOS**: Best-effort only — compiled on `macos-latest` CI on pull requests, manual dispatch, and `v*` release tags (keeping normal `main` pushes fast); no local iOS/macOS device available for manual testing. `calf-navigation` is excluded in favor of `commonMain` Compose navigation.
- **Desktop**: Cross-platform portable JAR/deb/msi packaging configured via Compose Desktop + `.github/workflows/release.yml`.
- **Wasm**: Manifest-only PWA with SVG icon (no asset-caching service worker, preventing stale `skiko.wasm`/JS on GitHub Pages). Browser `<canvas>` pixel limits apply only on Wasm.

## CI Status

- GitHub Actions CI (`ci.yml`) runs license header checks, JVM tests across core modules, `:app-desktop:compileKotlin`, Android Debug + R8 Release + Lint, Wasm production bundle + GitHub Pages deploy, and PR/tag iOS compilation.
- Release packaging workflow (`release.yml`) triggers on `v*` tags to build and attach Android, Wasm, and Desktop artifacts via GitHub Release.
- Container environment has Node.js only (no JDK/Kotlin/Gradle); full compilation and tests run in GitHub Actions CI.
