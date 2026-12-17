# Third-Party Notices

This project is licensed under the **MIT License** (see [LICENSE](LICENSE)) —
the broadest permissive license, chosen deliberately (user ruling 2026-12-17).
This file records every non-project dependency or derivation, and flags any
component whose license differs, so the MIT grant is never over-claimed.

## 1. Looking Glass (LKG) related code — status: NO LKG source is copied here

- **`mac2pico/.../core/ParallaxCore.kt` / `QuiltCore.kt`** are 1:1 Kotlin ports
  of the **project's own** `parallax.js` / `quilt.js` (M0 milestone, written in
  this project — see `m0-web-demo/quilt_frame/priv/static/assets/js/`, which is
  NOT part of this repository). The lenticular *domain conventions* they encode
  (the `_qs<C>x<R>a<A>` filename suffix, view-number raster semantics, flip
  model) are facts documented in the public Looking Glass ecosystem
  (ViewWeave quilt docs, LKG Unity SDK sample naming); conventions and domain
  facts carry no code-license obligation, and **no Looking Glass source file
  (parallax.js library, blocks.js, Unity SDK scripts, shaders) is copied into
  this tree**.
- **`@lookingglass/blocks.js`** (npm, v0.2.0) was researched as a cloud-content
  candidate and **NOT integrated** (JS-only library; blocks.glass API requires
  an LG-issued Client ID). Nothing from it is present.
- **Rule for future changes**: if any Looking Glass (or other third-party) code
  IS later ported or vendored into this repository, it must be listed here with
  its exact license. Any strongly-copyleft or attribution-heavy license
  (Apache-2.0, GPL family, LG-proprietary terms, …) must be called out as a
  separate component with its own notice, and the project-wide MIT grant must
  NOT be claimed to cover it.

## 2. Build/runtime dependencies (not redistributed in this repository)

| Dependency | License | Notes |
|---|---|---|
| PICO Spatial SDK 6.3.4 (`com.pico.spatial.*`) | **PICO proprietary** (resolved from PICO's Maven; subject to PICO developer agreement) | Gradle dependency only — the SDK binaries are NOT in this repository. Apps built with it are governed by PICO's SDK license terms, independent of this project's MIT license. |
| AndroidX / Kotlin / kotlinx.coroutines | Apache-2.0 / MIT-family | Standard Gradle dependencies; not vendored here. |
| PICO compose fork (ui-graphics 2.2.3 etc.) | PICO proprietary | Pulled transitively with the Spatial SDK; not vendored. |

Apache-2.0 dependencies (AndroidX, Kotlin stdlib ecosystem) are permissive and
compatible with an MIT-licensed project; they remain external Gradle
dependencies and are not redistributed. No GPL/AGPL or other strongly-copyleft
dependency is present.

## 3. m0-web-demo (NOT part of this repository)

The historical web demo (`m0-web-demo/`, Erlang/Phoenix) is excluded from this
repository (user decision 2026-12-17). For the record, its vendored
`phoenix.js` / `phoenix_live_view.js` and Phoenix/Elixir dependencies are
MIT-licensed; nothing there changes the analysis above.