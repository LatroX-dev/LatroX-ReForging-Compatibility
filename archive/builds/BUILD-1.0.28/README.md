# ReForging Companion 1.0.28

Adds `net.latrox.reforging.supplementaries.ShulkerShellCompatProvider` (early `ClassProcessor`) over Companion `1.0.27`.

When Supplementaries replaces `minecraft:shulker_shell` with `net.mehvahdjukaar.supplementaries.common.items.ShulkerShellItem`, upstream unconditionally attaches `DataComponents.EQUIPPABLE` (`EquipmentSlot.HEAD`) and helmet attributes. ReMatter's `SynthesisOutputs.validate()` rejects any synthesis entry carrying `DataComponents.EQUIPPABLE` (`minecraft:shulker_shell`), which aborts world loading.

`ShulkerShellCompatProvider` fails closed unless the target constructor still matches `ShulkerShellItem.<init>(Item$Properties)` initializing `DataComponents.EQUIPPABLE`, and rewrites the constructor in memory to delegate directly to `Item.<init>(Item$Properties)`. Original third-party archives remain unmodified and nested `reforging-compatibility-runtime-1.0.27.jar` is unchanged.
