# Changelog

All notable changes to this project will be documented in this file.  
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project tries to adhere to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased Changes]

### Changed

- **Forked and rebranded as `wbw's sable portals`** (modid `wbw_sable_portals`) on top of
  Immersive Portals for NeoForge 6.0.7; upstream module ids renamed to
  `wbw_sptl_core` / `wbw_sptl_misc` / `wbw_sptl_peripheral`.
- Declared hard dependency on Sable `>=2.0.3`.
- License: new code under PolyForm Shield 1.0.0; ImmPtl base stays Apache-2.0.

### Fixed

- Build: NeoForged maven reachable via `neoforged_maven_url` property override (GFW mirror).
- Build: removed unreachable `maven.tterrag.com` repository.
- Build: removed dead dependency `maven.modrinth:stitch:4.0.1` (404 on Modrinth, unreferenced).

## [6.0.7] - 2025-06-18

### Fixed

- Oritech animations not displaying ([#13](https://github.com/iPortalTeam/ImmersivePortalsModForNeo/issues/13)).
- ComputerCraft monitors not displaying anything ([#31](https://github.com/iPortalTeam/ImmersivePortalsModForNeo/issues/31)).

## [6.0.6] - 2024-12-22

### Updated

- Sync upstream (v6.0.6)
- Sodium compat (v0.6.0)
- Iris compat (v1.8.0) (experimental)

### Fixed

- Default config values being wrong

## [6.0.3] - 2024-10-20

### Added

- Initial port to NeoForge 1.21.1

### Known Issues

- Iris compatibility is not fully functional
- Crash with SecurityCraft

[Unreleased Changes]: https://github.com/iPortalTeam/ImmersivePortalsModForNeo/compare/v6.0.7...HEAD
[6.0.7]: https://github.com/iPortalTeam/ImmersivePortalsModForNeo/releases/tag/v6.0.7
[6.0.6]: https://github.com/iPortalTeam/ImmersivePortalsModForNeo/releases/tag/v6.0.6
[6.0.3]: https://github.com/iPortalTeam/ImmersivePortalsModForNeo/releases/tag/v6.0.3

