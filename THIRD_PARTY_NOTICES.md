# Third-Party Notices

## Immersive Portals (for NeoForge)

This repository contains code derived from **Immersive Portals for NeoForge**,
copyright © qouteall, Nick1st and the Immersive Portals contributors,
licensed under the **Apache License, Version 2.0** (full text in `LICENSE-APACHE-2.0`).

- Source: <https://github.com/iPortalTeam/ImmersivePortalsModForNeo>
- Imported from: branch `1.21`, commit
  `aede93a4865fe4aab5dd2781fb38ab3e5cecd63b` (reports `mod_version=6.0.7`),
  imported on 2026-12-26 as the root commit of this repository (snapshot import;
  the upstream git history is not included — see `docs/adr/0001-fork-immptl-neo.md`).
- Files under `src/main/java/qouteall/**`, the upstream mixin configuration JSONs,
  and any file that retains an Apache-2.0 header remain licensed under Apache-2.0.
- This project's new files and modifications are licensed under
  PolyForm Shield License 1.0.0 — see `LICENSE`
  (`Required Notice: Copyright wbw121124 & wbwdxh`).

No other third-party code is bundled inside the produced jar; all other
dependencies are resolved at build time and shipped as separate mods.
