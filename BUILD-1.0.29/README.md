# ReForging Companion 1.0.29

Compatibility update over frozen Companion 1.0.28:

1. Adds early `ClassProcessorProvider` (`net.latrox.reforging.ae2curios.Ae2CuriosCompatProvider`) restoring the public static `CuriosIntegration.ITEM_HANDLER` `EntityCapability` reference in memory on AE2 `26.1.15-beta`+ while keeping AE2's new live-stack `CuriosAccess` API intact, preventing `NoSuchFieldError` crashes in AE2 addons such as `AE2 WCWT 0.0.2`.
2. Extends `reforging_fruitful_compat` dependency `kiwi` in `META-INF/neoforge.mods.toml` from `[26.0.21+neoforge]` to `[26.0.21+neoforge,26.1)` after verifying binary compatibility with `Kiwi 26.0.22+neoforge`.
3. Extends `reforging_selling_quality` dependency `selling_bin` in `META-INF/neoforge.mods.toml` from `[1.6-NEOFORGE-26.1.2]` to `[1.6-NEOFORGE-26.1.2,2.1)` after verifying binary compatibility with `wd's Selling Bin 2.0-NEOFORGE-26.1.2`.
