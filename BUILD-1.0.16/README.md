# ReForging Companion 1.0.16 Development Overlay

Overlay build from the published, hash-verified Companion `1.0.15` binary (`fa6e5c15a1c39723bd096570e94cdb4e8ff9d01f10a638231a28395653b0f9b2`) and implementation sources (`9046b596c2ec144a54587effdcb57abf5427f262c86a4515f1a1dc777d719bfe`) for the 2026-11-16 mod update batch:

- Extend `PluginManifestRepair` to accept JAOPCA `6.0.3.4`, which retains the exact stale `kubejs.plugins.txt` hash (`728f94da66299ec0e9c4ff4babd71454b1b46358562414988f7ca6cc92019050`) and still omits `JAOPCAKubeJSPlugin.class`. Native bridge precedence in the archive or game classloader remains first.
- Add exact reviewed SHA-256 guards in `CurrencyVisualProvider` for Ember's Questing `1.9.0` (`MoneyReward`, `MoneyTask`, `Money`, and `QuestScreen`), retaining all previously reviewed `1.1.0`-`1.7.0` hashes and failing closed on unreviewed upstream changes.
- Verify Applied Oritech `1.0.7fix` (`1.0.7fix+26.1.2`) native `AddonSplicerBlockEntityMixin` and `MachineAddonSplicerOperationMixin` in `AppliedOritechSplicerProvider` (`ComputeFlags.NO_REWRITE`), and detect the reviewed 11-class native set in `AppliedOritechSplicerCompat.register()` so our priority-1 `SplicerBehaviors` wrapper is skipped when native ME addon dropping is active (preventing duplicate ME addon block drops while retaining legacy `1.0.7` support).
- Verify Replication AE2 Bridge `3.2.0.2.3` native idempotent `ModClientSetup.registerDriveCell` (`StorageCellModels.models().containsKey(item)` guard) in `CellModelReloadProvider` with `ComputeFlags.NO_REWRITE`, while retaining the legacy `3.2.0.2.1` rewrite.
- Widen runtime dependency ranges in `META-INF/neoforge.mods.toml` for independently verified upstream updates whose guarded classes remain byte-identical: `architectury` `[20.1.17,20.2)` (for `20.1.18`), `occultism` `[1.259.0,1.266)` (for `1.265.0`), and `titanium` `[4.0.16,4.1)` (for `4.0.17`).

The build updates five existing Java source files and `META-INF/neoforge.mods.toml`. All other early and runtime classes, including quest-editor authorization (`QuestAuthoring` and `reforging_questlock` mixins), remain byte-identical. Original third-party mod archives are never modified.

Run `python3 installation/mod-updates-20261116/companion116/build_companion116.py --output <new .local-build directory> --java-home <JDK 25 home>`. Offline JVM tests verify transformations and guards in isolation; assembled-pack runtime QA and publication remain deferred until batch release authorization.
