# ReForging Companion 1.0.20

Reproducible update over frozen Companion 1.0.19 for:
- **LAN Guest Waypoint Persistence (`LanMapIdentity`, `LanMapClientRoots`, `LanMapRoots`):**
  - Accepts any valid unicast remote peer when the cooperating integrated host sends `LanMapIdentity` (fixing `mcwifipnp` UPnP/public IP, DDNS, Tailscale/CGNAT, VPN, Direct Connect, Server List, and global IPv6 LAN guests).
  - Fixes silent fallback traps in `LanMapRoots` where unrelated `nativeRoot` manual flags, stray spawn-based `mw<x>,<y>,<z>` files/folders, `confirmedMultiworld`/`autoMWBinding` entries, omitted-Y (`~`) waypoints, or non-Overworld-only waypoints caused guests to drop back to `Multiplayer_<ip>` on subsequent joins.
  - Adds concise INFO logging on host identity transmission/receipt and client root selection.
- **Traveler's Backpack Curios & Sleeping Bag Compatibility (`reforging_tb_compat` + `TravelersBackpackCompatProvider`):**
  - Restores Shift+Right-Click ground placement (`rightClickUnequip`) from the Curios slot and Shift+Right-Click pickup (`rightClickEquip`) into Curios when `backSlotIntegration = true`.
  - Makes `SleepingBagButton` directly visible and clickable in `BackpackScreen` without needing `MoreButton` (`...`), guards client owner lookup in `SleepingBagButton.mouseClicked`, fixes quick-sleeping-bag placement on non-full blocks and blocked facings (with container close before `startSleepInBed` and guaranteed cleanup on any sleep failure), and strengthens `playerWakeUp` cleanup using `getSleepingPos()`.
  - Exact SHA-256 guarded on all 4 Traveler's Backpack 11.2.10 classes; original third-party archives remain untouched.
- **PF-EMI (`EMI - Port Forward`) `2.0.0+26.1.2` Compatibility (retaining `SEMI 1.1.24` support):**
  - Adds reviewed SHA-256 hashes and verified worker-status checks across `EmiLifecycleProvider`, `EmiSearchReloadProvider`, `EmiProfilerProvider`, `JemiLayoutProvider`, `CatalogReloadProvider`, and `NativeRecipeClassGuard` for `PF-EMI-26.1.2-NEOFORGE-v2.0.jar` (`1654612` / `9587229`).
  - Bridges `EmiLifecycleCoordinator` and `MachineRecipeViews` lazily via `MethodHandles` to support PF-EMI's `EmiPort.getRecipeMap()` / `getId()` / `getRecipe()` as well as SEMI's `ProxyRecipeManager` without any missing-class linkage failure.
