# Companion 1.0.8 development source

The current batch has release-finalization authorization. Building, isolated
validation, native gameplay acceptance and publication have separate evidence
records. The published 1.0.7 input archives remain immutable.

## Heat Generator fractional energy

The reviewed native `TileEntityHeatGenerator.simulate` computes a double from
its heat and Carnot-efficiency model, truncates it to an integer, applies
`MAX_PRODUCTION`, and inserts it through the native energy container. Around
300 K with the original passive heat setting of 7, one adjacent lava contact
yields approximately 0.305 FE/t after warm-up;
discarding the fraction each tick makes this zero forever.

The new early provider transforms only the reviewed Heat Generator class. It
retains the complete preceding heat calculation and following native heat-loss
simulation. An own method template replaces the integer conversion/insertion
sequence and introduces one private transient `SimpleDoubleJournal` field.
Unchanged journal/energy container API classes are independently guarded by
their reviewed class hashes. No third-party archive is patched on disk.

The helper runs only with an initialized `ServerLevel` and a transaction. It
clips new input to the original integer per-tick cap, adds a previously earned
fraction, inserts at most that cap, and retains less than one FE. A prior
fraction can survive a capped tick; this never banks excess incoming heat or
permits output above the cap. Discarding that old fraction whenever the sum
reaches the cap would itself lose mean output under low configured caps.

Invalid/nonpositive input, disabled output, a full buffer, partial/rejected
insertion or invalid carry clears the remainder. The installed
`BasicEnergyContainer.insert` returns the **accepted amount** (not the old API's
unaccepted remainder), and the helper compares it accordingly. Journal snapshots
roll back the carry with energy when a nested or root transaction aborts. The
field is not serialized, copied to items or shared between generators; unload
can discard less than one FE but cannot duplicate it.

This provider is separate from the pack's requested lava-capacity, fuel-rate
and passive-heat settings. The provider itself raises no heat constant or
native output limit. The current pack candidate separately sets passive heat
to 14; its stronger output still needs the batch's balance/gameplay checks.

## Workbench shift transfers

Refurbished Furniture 1.0.23 has twelve input slots, followed by its result
preview and then the player inventory. Both outbound `quickMoveStack` ranges
start at the input container size, which includes the preview. A result can
therefore merge with itself during shift-crafting: three six-leaf crafts
produce four hedges. Input transfers can also merge into a matching preview.

The independent early Workbench provider verifies the original target class
hash and every affected argument sequence before inserting `+1` into the two
outbound starts. The player-to-input end, input-slot comparison, recipes,
ordinary crafting and all other methods remain unchanged. It introduces no
Minecraft type imports or required dependency: if the target class is absent,
the processor does nothing; changed target bytecode fails closed for review.
The existing nested runtime archive is unchanged from the preceding 1.0.8
candidate. Original third-party files remain immutable.

The isolated regression test executes the actual native `quickMoveStack` and
Minecraft `moveItemStackTo` instructions. Its controlled slot/item and crafting
data fixture reproduces the original duplication, checks exact conservation,
full and partial capacity, both outbound ranges, the unchanged inbound range
and rejection of changed class/structure or repeated transformation. Other
Workbench fields and methods are compared byte for byte. Native world/menu
acceptance remains a separate test with real recipes, inventories and power.

## Finalization build

Build into a fresh directory after batch authorization:

```sh
python3 installation/next-update-20261101/companion108/build_companion108.py \
  --base-dir .local-build/release-0.3.1/companion107-candidate3 \
  --mods /path/to/the/reviewed/TEST/mods \
  --output .local-build/release-0.4.1/companion108-candidate6
```

The builder verifies the published 1.0.7 binary/source hashes and the reviewed
native target/dependency class hashes. It adds only the two providers, their
processors, the inert heat method-template resource, registration and 1.0.8 source/version
metadata. All existing production classes stay byte identical. The nested
runtime changes only its KubeJS dependency range from the obsolete exact 8.0.7
pin to the same 8.0 API line; independent exact class guards remain in place.
This allows the reviewed unchanged 8.0.8 classes without claiming compatibility
with unknown future bytecode. Building does not test, deploy, publish or modify
profiles.

Run the standalone validator against the assembled candidate and current native
mod directory:

```sh
python3 installation/next-update-20261101/companion108/validate_companion108.py \
  --candidate .local-build/release-0.4.1/companion108-candidate6 \
  --mods /path/to/the/reviewed/TEST/mods
```

The validator checks source/license coverage, privacy, immutable prior classes,
actual Heat Generator transformation and executed compiled helper bytecode.
Native energy containers, rate limiters and root/nested transaction journals
cover finite/invalid input, caps, accumulation, full/partial/rejected output,
rollback and separate generator state. The surrounding tile/world shell is
replaced in this isolated test. A test-only MekanismAPI bootstrap retains its
original service-lookup method while omitting unrelated game registries; no
energy or transaction implementation is replaced.

Current KubeJS 8.0.8 component bridges and plugin manifest handling, Ember 1.3.1
currency/wallet bytecode and Nautec 2.0.22 atlas adapters are checked against the
actual new archives. Native FML early/Jar-in-Jar discovery and every current
Companion dependency range are checked for client and dedicated-server sides.
Expected provider and runtime inventories come from the assembled metadata,
without obsolete provider-count assertions.

Native gameplay acceptance remains separate: actual server thermal generation
with zero/one/multiple lava contacts, active coal and lava-bucket operation,
output extraction, menu values, save/reload and autonomous client reload checks.
The validator never launches a game, modifies a profile or publishes a file.

Source provenance: installed Generators 1.4 class SHA256
`fcc584be2f1d89818aafbe2347afe3501c7a14b0f63770db2075c151ead6f27c`,
Version Locked source commit `8bcf47fa6757e79ccda528837c2177e87d34c4f9`;
core class/API evidence comes from installed Mekanism 2.11, with matching source
at commit `8bb9b2cc6735e0e86d536a4857e39c5ed122c5e7`.

Workbench provenance: original Refurbished Furniture 1.0.23 `WorkbenchMenu`
class SHA256 `a69f58a230bc16c7f37a90a245c98e6f2d4f3807acb964f4b8f5ae65a72b3b76`;
native `AbstractContainerMenu` test reference SHA256
`04f5bf088c302ee29e778294c9dc16e9fe3d9991bf1d5307638e7ea6b5e9f348`.
Only our MIT-licensed transformation and tests are included in the additions;
the third-party class bytes used by the tests remain external inputs.
