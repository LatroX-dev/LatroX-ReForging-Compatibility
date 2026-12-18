# ReForging Companion 1.0.31

Incremental compatibility update over frozen Companion 1.0.30 adding the optional guarded `reforging_animal_compat` runtime component:

1. Adds `reforging_animal_compat` (`reforging_animal_compat.mixins.json`) extending Animal Weights `HabitatScanner#isFeedingTroughWithFood` and `HabitatScanner#eatFromFeedingTrough` so `smartfeedingtroughs:smart_trough` (all 4 inventory slots) satisfies grazing requirements and consumes matching animal food alongside upstream `animal_feeding_trough:feeding_trough`.
2. Strictly optional-guarded via `AnimalTroughMixinPlugin` (verifying both `animalweights` and `smartfeedingtroughs` are present plus exact `HabitatScanner` method descriptors) with compatible optional ranges `[1.2.0,2.0)` so upstream patch releases continue to work cleanly without modifying any third-party archives.
