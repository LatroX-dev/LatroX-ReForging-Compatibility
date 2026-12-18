# ReForging Companion 1.0.26

Builds Companion `1.0.26` cleanly on top of frozen `1.0.25` (`6cdc5d9f8a689c881a8184df0eba05f44434a351e0fc51ea1e13b6d158310c17`) with zero upstream JAR modifications.

## Scope

- Adds runtime NeoForge component `reforging_harvest_band` (`HarvestBandCompatMod`, `HarvestBandMixinPlugin`, `HarvestBandItemMixin`, `PlantClassifier`, `HarvestBandCompat`) guarded by `IMixinConfigPlugin` structural bytecode verification against `com.forsakenrelics.HarvestBandItem` and supporting Forsaken Relics classes.
- Extends the Harvest Goddess Band to support modded field crops, right-click-harvestable plants, fruit leaves, trellises, vines, mushroom colonies, and ore canes without destroying plants or losing `BlockEntity` traits, double-block state, or `Quality Food` bonuses.
- Preserves vanilla mode separation (`Crops` vs. `Everything` vs. `Gather only`) and extends `Verdant Growth` to bonemealable modded plants while respecting `isBonemealSuccess` rules (such as Mystical Agriculture) and preserving blockstate properties.
- Extends `AppliedOritechSplicerProvider` (early) and `AppliedOritechSplicerCompat` (runtime) to verify and accept **Applied Oritech `1.0.9`** (`9950899`) `@WrapOperation` splicer mixins alongside `1.0.7fix` (`9570341`) and legacy `1.0.7`, keeping native ME addon drops and `SplicerOperation` scope intact without duplicate registration.
- Updates `DefaultsSyncEngine` (`reforging_defaults_sync`) so the OmniWheel row label dynamically reflects the active wheel and keybind action counts from the source profile (for example `23 Wheels · 135 Actions` in Revision 7).
