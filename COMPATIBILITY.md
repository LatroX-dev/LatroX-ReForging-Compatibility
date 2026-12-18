# Compatibility notes

Companion 1.0.32 targets ReForging 0.84.1 on Minecraft 26.1.2. The build uses NeoForge 26.1.2.130. Runtime version ranges and dependencies are declared in [the embedded mod metadata](src/runtime/resources/META-INF/neoforge.mods.toml). The early layer also checks specific resource contents or class layouts before applying targeted fixes.

## What to check in game

- **Immersive Optimization** uses a server-thread snapshot when its worker needs forced chunk tickets. Test loading and unloading a forced area across a restart.
- **Supplementaries, Refined Types and Just Enough Breeding** use the matching native data conditions. Check the soul disk advancement with the disk unavailable and verify the Moobloom transformation recipe after reload.

## Reporting a problem

[Open an issue](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/issues) with both version numbers, the affected mod and its version, the client or server context and the shortest repeatable steps. Include what you expected and what actually happened. Mention whether the issue survives a resource reload, rejoining or restarting.

Share only the relevant log lines. Remove account data, server addresses, local paths and credentials. Do not upload entire game folders or worlds.
