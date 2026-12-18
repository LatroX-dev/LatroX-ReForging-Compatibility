# ReForging Companion 1.0.17 Development Overlay

Overlay build from the published, hash-verified Companion `1.0.16` binary (`529dd0f447ed1d931abdbc64cf355d0232569300b06afc1e7c0ab4d68ca76d71`) and implementation sources (`bda7ef811ccdef15b183a5ba48dda87cd2ceb96edc6ce2656143d2f23c1e4249`) for the 2026-11-21 mod update batch:

- Update `ViewerCompatProvider` for JEI `29.54.0.116` (`9700391`), which removes R8 shrinking: accept the un-shrunk `IngredientFilter` hash while keeping `IngredientFilterConfigAccess`, and verify `AnvilRecipeCategory.<init>` preserves `this` natively (`NO_REWRITE`) while retaining the legacy R8 constructor rewrite for `29.53.x`.
- Update `CatalogReloadProvider` (`PluginManager`) and `FruitfulProvider` (`RecipeTransferManager`) with exact reviewed JEI `29.54.0.116` SHA-256 guards while preserving fail-closed rejection on unreviewed hashes and full legacy support.
- Widen runtime dependency ranges in `META-INF/neoforge.mods.toml` for independently verified upstream updates backed by exact SHA-256 guards: `occultism` `[1.259.0,1.270)` (for `1.266.0`), `jei` `[29.53.0.112,29.55)` (for `29.54.0.116`), and `oritech` `[2.0.0-exp13,2.0.0-exp15)` (for `2.0.0-exp14`).

The build updates three early Java source files and `META-INF/neoforge.mods.toml`. All runtime Java classes, quest-editor lock classes (`QuestAuthoring` and `reforging_questlock` mixins), and all other early providers remain byte-identical. Original third-party mod archives are never modified.

Run `python3 installation/mod-updates-20261121/companion117/build_companion117.py --output <new .local-build directory> --java-home /opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`. Offline JVM tests verify transformations, fail-closed guards, and Maven version ranges in isolation; assembled-pack runtime QA and publication remain deferred until batch release authorization.
