# LatroX ReForging Compatibility

Compatibility fixes for [LatroX's Xtreme - Tech ReForging](https://www.curseforge.com/minecraft/modpacks/latroxs-xtreme-tech-reforging) on Minecraft 26.1.2 with NeoForge. The Companion keeps the original mods intact and applies integration fixes while the pack loads and runs.

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/latrox-reforging-compatibility) · [Releases](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/releases) · [Report a compatibility issue](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/issues) · [Pack sources](https://github.com/LatroX-dev/ReForging) · [Build guide](docs/BUILDING.md)

## For players and server operators

Install the matching ReForging client or server pack. It selects the Companion and mod versions tested together. Keep the client and server on the same pack release. Installing the latest Companion on an older pack can break integrations.

[Companion 1.0.34](CHANGELOG.md) speeds up natural growth for GrowableOres canes. Check your pack's manifest for the version it includes.

| Companion | ReForging | Release notes |
| --- | --- | --- |
| [1.0.33](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/releases/tag/v1.0.33) | 0.85.0 | [Changes](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/blob/v1.0.33/CHANGELOG.md) |
| [1.0.32](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/releases/tag/v1.0.32) | 0.84.1 | [Changes](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/blob/v1.0.32/CHANGELOG.md) |

See [compatibility notes](docs/COMPATIBILITY.md) for what the fixes cover and how to reproduce a problem. The [release downloads](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/releases) include the mod JAR, a versioned sources ZIP and SHA-256 checksums. The automatically generated GitHub source snapshots contain this entire repository.

## For developers

[Build the Companion from source](docs/BUILDING.md) with JDK 25, Python and the listed game and mod libraries. Both the checkout and the 1.0.34 sources ZIP include the full builder and all 341 implementation sources across 83 components. Neither requires a previous Companion binary.

| Path | Purpose |
| --- | --- |
| [src/early](src/early) | Loader integrations, resource adapters and class processors |
| [src/templates](src/templates) | Methods compiled for use by a processor |
| [src/runtime](src/runtime) | Embedded runtime mod, mixins, integrations and assets |
| [build-support](build-support) | Compiler inputs, archive membership and the [source manifest](build-support/source-manifest.json) |
| [tests](tests) | Offline checks for the build and selected Java integrations |
| [docs](docs) | Build instructions, compatibility notes and notices |
| [archive](archive) | Historical builds, regression fixtures and revision notes |

Run `python3 -B -m unittest -v` from the repository root to check the source tree without a game installation. The [build guide](docs/BUILDING.md) explains how to reproduce both release files and run the Java tests.

## License and credits

The original Companion code is distributed under the [MIT License](LICENSE). Keep the component licenses and notices with any redistribution. In particular, see the credits for [Sushi Go Crafting](src/runtime/resources/META-INF/reforging/components/reforging-sushi-compat-26.1.2-1.0.0/THIRD_PARTY_NOTICES.txt), [Quality Food](src/runtime/resources/META-INF/reforging/components/reforging-qualityfood-fd-compat-26.1.2-1.0.0/LICENSE-quality-food.txt) and [Stoneholm](src/runtime/resources/META-INF/reforging/components/reforging-structure-compat-26.1.2-1.2.0/META-INF/NOTICE-structure-repair.txt). See also the [Clumps update check notice](docs/notices/NOTICE-Clumps-updates.txt). External mods and game libraries retain their own licenses.
