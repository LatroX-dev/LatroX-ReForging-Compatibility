# Worn backpack placement

With Curios active, sneak and right-click with an empty main hand on solid ground or on top of a hopper, chest, barrel, dispenser or dropper. Hopper implementations and tagged chests and barrels are supported without treating every item port as a floor. Only the space immediately above that support may receive the backpack. Other clicks remain available to the targeted block. Pickup and manually held items keep their existing behavior.

# CreativeCore client styles

The client setup event can run before the first resource pack reload. With CreativeCore present, use its bootstrap style if its default resource is still unavailable. CreativeCore's own reload listener then reads the active packs. A later resource reload uses that same listener. The dedicated server has no client hook.

# Pack compatibility

Client resource corrections match the selected mod pack ID and the original file's SHA-256. A changed file or a separate pack keeps its own data. The rule table supplies missing model texture keys, selects per-item bases for special renderers and resolves redundant guide item links while preserving the original page text. Changes to upstream assets require rechecking each rule. The FTB icon lookup respects active pack filters on the eleven legacy markers.

When XP Obelisk is installed, missing client models for its source and flowing fluid use its Architectury textures and tint after the native registration event. Existing models take precedence.

Parallel registry decoding can construct multiple composite biome selectors against the same named holder set. The callback list on a newly constructed set uses snapshot iteration when the original implementation is an ArrayList. Listeners added while a bind is in progress take effect on the next bind. This keeps callbacks outside any registration lock.

The common hooks distinguish the kiwi gift table from entity drops and give spirit recipes the standard category used by the book. Single-slot cutting, fermenting and essence recipes report their actual item ingredient for placement metadata. Their fluid, essence and item checks remain in the machines. All hooks are optional for their respective mods.

The Advanced Loot Info plugin is discovered through its own entrypoint. It displays the registered variant, book, card name or aspect for selected data components. It does not change item stacks, drop rates or loot tables.

Known invalid archive paths have valid names for both discovery and direct reads. The aliases require the original pack and byte-identical data. Existing valid entries keep priority. Regenerate the mapping with make_paths.py after reviewing the upstream archives.

The shipping bin uses the existing Farming for Blockheads context for its unchanged default loot table. Only its declared type is adjusted after registering the original context. Other tables, custom packs and drop values stay untouched.

Four stale Dimensional Dungeons guide references now point at the recipes in the installed version. JEI Worldgen lists the possible gem drops in addition to the silk-touch ore for two Jewelry veins.

The client compacts verified animation sheets without changing displayed frames, timing, interpolation or generated mipmaps.

The optional Advanced Loot Info integration supplies additional quantity and modifier information for supported loot types. Actual loot and trading rules are unchanged.

# Build

Use rebuild.py as described in the root README.txt. The earlier build_companion133.py and its input lists document the initial development stage. The release uses classpath.json and source-manifest.json.

# Integration

The resource adapter removes only the duplicate mandatory entry for the optional Alfsteel Spreader from the reviewed Botania axe tag. Energized Power integrations are selected according to the available RRV classes. Functional mana and air bottles remain outside the nutrition browser unless a data pack assigns them nutrients.
