# ReForging Companion 1.0.27

Builds Companion `1.0.27` deterministically on top of frozen `1.0.26` (`de744894689939508c704a3b722153f82abbfc90c13dc0c8130b9ad4029da769`) with zero `.class` changes and zero upstream JAR modifications.

## Scope

- Extends the `reforging_oritech_splicer` dependency range on `oritech` in `META-INF/neoforge.mods.toml` from `[2.0.0-exp13,2.0.0-exp16)` to **`[2.0.0-exp13,2.0.0-exp17)`** after confirming all 8 guarded Splicer API and `SoulFlowersBlock` classes remain byte-identical between `oritech-2.0.0-exp15.jar` and `oritech-2.0.0-exp16.jar` (`9954661`).
- Keeps all early and runtime Java bytecode identical to Companion `1.0.26` (`runtimeDelta == ["META-INF/neoforge.mods.toml"]`, zero `.class` additions/modifications/removals, `questEditorLockChanged = false`).
