# FrankenTile

**FrankenTile** (`net.hordeslop.frankentile`) is a 100% client-side, open-source tiled image upscaler for [AI Horde](https://aihorde.net).

It breaks large images into overlapping tiles, upscales them remotely using **Alchemist** or **img2img (`i2i`)**, and stitches the results back together with premultiplied-alpha feathered overlap blending and source-anchored linear-RGB color matching — across **Android, iOS *(best-effort)*, Desktop (JVM), and Web (Wasm)**.

## Highlights

- **Zero backend servers, zero telemetry** — traffic goes strictly between your device and AI Horde.
- **Kudos-safe workflow** — pre-flight `dry_run` cost estimates, single-tile test mode, crash-resumable checkpoints, and separate **Pause** (keep active Horde tasks alive) and **Cancel** (`DELETE` active tasks) controls.
- **Clean seams** — premultiplied-alpha feathering (`Cosine`, `Smoothstep`, `Linear`), edge padding, optional transparent-pixel RGB stripping, source-anchored linear-RGB color matching, and offline re-stitching at zero kudos cost.
- **Multiple formats** — upload as `WebP`, `PNG`, or `JPEG`; export as `Match Source`, `WebP`, `PNG`, or `JPEG`.

## Documentation

- [Development Guide](docs/DEVELOPMENT.md) — repository layout, modules, toolchain baseline, CI, and roadmap status.
- [Contributing](docs/CONTRIBUTING.md) — licensing rules, commit message policy, and workflow.
- [Working Notes](docs/NOTES.md) — verified AI Horde v2 behavior and platform constraints.

## Links

- Web target (GitHub Pages): `https://horndogcop.github.io/frankentile/`
- Source: `https://github.com/horndogcop/frankentile`

## License

Dual-licensed under your choice of [Apache-2.0](LICENSE-APACHE) or [Unlicense](LICENSE-UNLICENSE).
