# Compatibility notes

Companion 1.0.34 builds against the ReForging 0.85.0 mod set on Minecraft 26.1.2 with NeoForge 26.1.2.130. Runtime version ranges and dependencies are declared in [the embedded mod metadata](../src/runtime/resources/META-INF/neoforge.mods.toml). The early layer also checks specific resource contents or class layouts before applying targeted fixes.

## GrowableOres

The [natural growth adjustment](../src/runtime/java/net/latrox/reforging/resourcecompat/OreCaneGrowth.java) targets GrowableOres 3.8.0. It covers vanilla chunk ticking and the sparse section path in Lithium 0.24.7. A new ore cane segment takes five eligible random ticks two thirds of the time and six otherwise. This averages 16/3 selections instead of 16. The time between selections still varies.

Existing canes keep their saved age. GrowableOres still checks the height limit and the space above each cane. The adjustment leaves ordinary sugar cane, the global random tick speed and direct accelerator calls unchanged.

## What to check in game

- **GrowableOres** should grow in both sparse and dense sections. Check a blocked top, the height limit, harvest and regrowth, saving and reloading, watering cans and growth accelerators.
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
