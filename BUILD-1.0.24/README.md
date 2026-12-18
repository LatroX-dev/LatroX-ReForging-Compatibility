# ReForging Companion 1.0.24

Incremental compatibility and UX update built directly over frozen Companion `1.0.23` (`9877681` / sources `9877781`):

1. **Redesigned 2-Column Pack Settings Manager (`DefaultsSyncScreen`):**
   - Scrollable Master-Detail layout with tri-state category checkboxes, clear color-coded update/custom badges (never mislabeling customized categories as "Up to date"), wrapped full category descriptions, and a scissor-clipped Diff Inspector showing every individual entry's `Current -> Pack Default` mapping (`Alt+V`, `F10`, `Arrow (2)`, etc.).
   - Supports per-entry toggling, explicit opt-in `+ Custom` override to reset personal binds/settings back to pack defaults, a `Synced: Hidden/Shown` filter, instant in-screen verified result feedback (including on `TitleScreen`), and 2-click `Restore Backup`.
   - Accessible from both **Options** and **Controls -> Key Binds** (with live pending update counter) in addition to the one-time upgrade prompt and `/reforging defaults`.
2. **Reliable Live Sync, Verification & Restore (`DefaultsSyncEngine` + `DefaultsSyncClient`):**
   - Plans diffs against live in-memory `Minecraft.options.keyMappings` and live mod settings merged over disk files so planning is never stale.
   - Verifies applied keybinds, OmniWheel profiles, presets, `.cfg`, and `.css` edits back from both disk and memory.
   - Adds guarded live in-memory reloads for **Keybind Atlas** (`KeybindSets.saveSelected`), **OmniWheel** (`OmniWheelClientRuntime.profileManager().reload()`), and **Inventory Profiles Next** (`ConfigScreenSettings.saveLoadManager.load()`) alongside **Xaero's Minimap** (fixing `cfg_merge` `applyWhenMissing`) and **PF-EMI**, preventing mods from overwriting applied defaults on exit.
   - Adds `listBackups` and atomic `restoreBackup` (with `pre-restore-*` safety snapshot) plus full live reload of all restored files.
3. **Traveler's Backpack Curios Shift+Right-Click Re-Equip & Veto Compliance (`reforging_tb_compat`):**
   - Moves placed-backpack Curios pickup (`TravelersBackpackCuriosHandler.onRightClickPlacedBackpack`) to `EventPriority.HIGH` so it executes before Traveler's Backpack's `NORMAL`-priority hand-pickup fallback, while keeping ground placement (`onRightClickGroundPlace`) at `EventPriority.NORMAL`.
   - Replaces direct `BackpackWrapper.getPlayersUsing()` bytecode binding (`ArrayList` in `11.2.9` vs `LinkedHashSet` in `11.2.10+`) with a cached reflective `Collection<?>` check that fails closed on errors.
   - Routes ground placement through NeoForge's regular `ItemStack.useOn` / `CommonHooks.onPlaceItemIntoWorld` (enforcing target permissions, Adventure mode `CAN_PLACE_ON`, `UseItemOnBlockEvent`, `EntityPlaceEvent`, and snapshot rollback) and authoritative Curios `extractItem` (enforcing `PREVENT_ARMOR_CHANGE`, `ICurio.canUnequip`, and `CurioCanUnequipEvent`) with rollback on failure.
   - Enforces `level.mayInteract`, Adventure `mayBuild`, `CommonHooks.fireBlockBreak` (`BreakBlockEvent`), Curios `activeStates` + `isItemValid` + `insertItem` on pickup with full placed-block rollback on insertion failure.
