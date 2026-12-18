# Companion 1.0.14 development overlay

Two own early providers are adapted to reviewed upstream releases: Hextale 1.10.0 keeps research-gated recipes discoverable through JEI/EMI without changing research or crafting permissions; Applied Thaumaturge 1.1.0 already contains the native Thaumaturge API calls and is left unchanged after exact class and call-shape checks. Legacy reviewed classes retain their original adaptation.

All runtime classes, including quest-editor authorization, material recipe grouping, machine output conservation and temporary-wolf protection, remain byte-identical to Companion 1.0.13. Compilation does not establish runtime acceptance. Transformation checks, native recipe/quest screens and gameplay checks remain pending explicit release finalization.

The builder requires the published 1.0.13 binary and source archive, the recorded Java 25 compilation dependencies and the two Java sources. It writes only a fresh local build directory; it never installs, starts Minecraft or publishes.

Candidate 2 adds the exact JER LootTableHelper guard for valid empty Optional loot tables. All other production changes are identical to dev1. Original immutable dev1 artifacts remain intact. Native acceptance is recorded separately.
