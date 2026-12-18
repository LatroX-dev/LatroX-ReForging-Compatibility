# Compatibility notes

Companion 1.0.33 targets ReForging 0.85.0 on Minecraft 26.1.2. The build uses NeoForge 26.1.2.130. Runtime version ranges and dependencies are declared in [the embedded mod metadata](../src/runtime/resources/META-INF/neoforge.mods.toml). The early layer also checks specific resource contents or class layouts before applying targeted fixes.

## What to check in game

- **Traveler's Backpack** leaves connector interactions available while sneaking. To place the worn backpack, use an empty main hand on solid ground or on top of a hopper, chest, barrel, dispenser or dropper.
- **Sushi Go Crafting** synchronizes ingredients on the cutting board. Check insertion by hand and by automation. The rice cooker waits for rice, water and output space before using fuel. The red slot accepts furnace fuels, including wood. The four blue slots hold rice.
- **Botania Revived** keeps its optional Alfsteel Spreader entry while removing a duplicate required reference from the affected axe tag. **Energized Power** loads optional viewer integrations only when their targets exist.
- **Dynamic Nutrition** treats the reviewed mana and air bottles as utility items unless a data pack explicitly assigns nutrients.
- **Recipe viewers and resources** include fixes for recipe displays, loot entries, textures and CreativeCore style initialization.
- **Immersive Optimization** uses a server-thread snapshot when its worker needs forced chunk tickets. Test loading and unloading a forced area across a restart.
- **Supplementaries, Refined Types and Just Enough Breeding** use the matching native data conditions. Check the soul disk advancement with the disk unavailable and verify the Moobloom transformation recipe after reload.

## Reporting a problem

[Open an issue](https://github.com/LatroX-dev/LatroX-ReForging-Compatibility/issues) with both version numbers, the affected mod and its version, the client or server context and the shortest repeatable steps. Include what you expected and what actually happened. Mention whether the issue survives a resource reload, rejoining or restarting.

Share only the relevant log lines. Remove account data, server addresses, local paths and credentials. Do not upload entire game folders or worlds.
