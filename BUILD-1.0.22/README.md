# ReForging Companion 1.0.22 — GLFW Input Safety, ACM Lang Repair, Mipmap 4 Coverage & OmniWheel Hover Info Pill

Builds Companion `1.0.22` on top of frozen published Companion `1.0.21` (`3fa8b32029a82376496beddf5087b9f9e7ba218501eca4ad003a921701132f87`), keeping the embedded runtime JAR and all original third-party mod archives untouched.

## Included Early Fixes
1. **Invalid GLFW Key & Mouse Button Guard (`net.latrox.reforging.initsafety.KeyDownGuardProvider`, `reforging:unknown_keydown_guard`):**
   - `com.mojang.blaze3d.platform.InputConstants.isKeyDown(Window, int)`: returns `false` before calling `GLFW.glfwGetKey` when `key < 32 || key > 348`, eliminating `65539: Invalid key -1` spam from unbound keybinds (`OmniWheel 2.1.0`, `Building Gadgets 2`, `Oritech`).
   - `org.anti_ad.mc.common.input.KeyCodes.isKeyDown(int)` (`libIPN 6.9.0`): returns `false` unless `keyCode` is a valid GLFW key (`32..348`) or a valid libIPN-encoded GLFW mouse button (`-100..-93` -> `0..7`), preventing `KEY_UNKNOWN (-1)` from computing `-1 + 100 = 99` and emitting `65539: Invalid mouse button 99`.
2. **`Another Config Manager 1.1.0.0.0` Lang Syntax Repair (`net.latrox.reforging.resources.AcmLangGuardProvider`, `reforging:acm_lang_json_guard`):**
   - Intercepts `ClientLanguage.appendFrom` strictly for `mod/another_config_manager` and exact known SHA-256 digests of the broken `en_us.json` / `it_it.json` files, repairing the single line-11 `,,` double-comma typo in memory without redistributing upstream JSON. Future updated upstream files pass through untouched.
3. **`Drink Beer Refill` `36×36` Mipmap Level 4 Coverage (`net.latrox.reforging.clientedge.SpriteMipmapTemplate`):**
   - Adds the three `36×36` kvass block sprites (`drinkbeer:block/beer_mug_night_howl_kvass_paw`, `beer_mug_night_howl_kvass_pow`, `recipe_board_beer_mug_night_howl_kvass_paw`) with `4×` nearest-neighbor expansion (`144×144`, `lowestOneBit = 16`), restoring full `mipmapLevels = 4` across the `blocks` atlas.
4. **OmniWheel Hover Info Pill (`net.latrox.reforging.clientedge.OmniWheelHoverPillProvider` + `OmniWheelHoverPillTemplate`, `reforging:omniwheel_hover_pill`):**
   - Hooks `de.artemis.omniwheel.client.overlay.OmniWheelOverlay.render` immediately after `drawCenterPanel(...)` (inside the wheel scale matrix) to render a sleek obsidian-cyan glass info pill beneath the outer ring showing **`Mod Name | Full Uncut Action Description`** on hover in both root and submenus, with automatic `ModList`/namespace fallback for custom entries.

## Build
```bash
python3 installation/mod-updates-20261127/companion122/build_companion122.py \
  --output .local-build/mod-updates-20261127/companion122-dev3 \
  --java-home /opt/homebrew/Cellar/openjdk/25.0.2/libexec/openjdk.jdk/Contents/Home
```
