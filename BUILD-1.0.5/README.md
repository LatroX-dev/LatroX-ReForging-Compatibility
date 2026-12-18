# Companion 1.0.5 compatibility overlay

The separate overlay admits the reviewed Ember's Questing 1.3.0 and JEI 29.53.0.115 class bytes while retaining the existing structural checks. The two JEI dependency entries now allow `[29.53.0.112,29.54)`; unreviewed changes to guarded classes still stop processing.

Ember's `QuestScreen.updateHeader()` has the same instructions as 1.2.0 after constant-pool index normalization. Its wallet visibility branch, shop local and `Money.enabled()` gate are unchanged. `MoneyReward`, `MoneyTask`, `Money` and the bundled LDLib text renderer are byte-identical. New quest features and saved progress are not rewritten.

JEI 29.53.0.115 adds an ingredient-type visibility snapshot to `IngredientFilter`. The final `config` field, its descriptor, the factory used by Thaumaturge and all JEI API class bytes are unchanged from 29.53.0.114. The accessor injection retains its target hash guard and additionally rejects an existing accessor method with the same name. The Anvil constructor target is byte-identical.

JEI 29.53.0.115 also changes the private recipe-transfer lookup from `(Class, MenuType, IRecipeType)` to `(AbstractContainerMenu, IRecipeType)`. Fruitful Fun's original `@WrapMethod` still expects the old signature and fails during real Mixin application. The existing Fruitful provider now checks both original class hashes and their precise method shapes. For the reviewed JEI 113/114 class, it leaves the original wrapper unchanged. For the reviewed 115 class, it replaces that wrapper in memory with a static `@ModifyReturnValue` on the private `getMenuType` helper. Only Fruitful Fun's brewer menu type maps to the vanilla brewing-stand type; all other values and the original unsupported-menu fallback remain unchanged. The upstream JARs and JEI's transfer selection algorithm are preserved.

Build only, using immutable 1.0.4 binary/source archives and the retained portable library map:

```sh
python3 -B tools/portable/companion_updates_20261101.py --output .local-build/mod-updates-20261101/companion-1.0.5
```

The command compiles the three own providers and emits the independent numeric Companion 1.0.5 archive and complete source ZIP. It does not modify a Minecraft instance or third-party archive, launch the game, run tests or publish anything. All other production classes are retained byte-for-byte from the accepted 1.0.4 bundle. Archival build recipes use generic example workstation roots; original private evidence and immutable input archives are not modified.

Validate an existing candidate separately:

```sh
python3 -B installation/mod-updates-20261101/companion/validate_companion105.py \
  --candidate .local-build/mod-updates-20261101/companion-1.0.5 \
  --mods /path/to/TEST/mods --before-mods /path/to/before/mods \
  --legacy-jei113 /path/to/jei-26.1.2-neoforge-29.53.0.113.jar \
  --discovery-log /path/to/TEST/logs/latest.log
```

The validator transforms actual Ember 1.2/1.3 and JEI .114/.115 originals using the final providers, rejects unknown hashes and changed structural anchors, analyzes emitted method stacks, and executes the native and patched wallet expressions on the JVM. It reproduces the exact unpatched Fruitful/JEI 115 failure with real MixinExtras 0.5.5, applies the corrected mixin successfully, and checks original JEI 113/114 MixinExtras transformations. The emitted menu-normalization branches and exception fallback execute in an isolated JVM probe with registry access substituted by identity fixtures. It also exercises real FML early-service, module, processor and nested-mod discovery on both sides, all 54 Companion dependency constraints, complete source/license inventories and public-archive exclusions. The evidence directory must be fresh. Omitting the native startup log limits the version crosscheck to current archive metadata and the exact unchanged Fruitful Fun archive's previously observed fallback version.

Real client checks remain a separate requirement for the journal wallet, currency icon, quest UI and JEI/EMI recipe/search integration. Isolated transformations and FML discovery do not establish gameplay or save-migration acceptance.
