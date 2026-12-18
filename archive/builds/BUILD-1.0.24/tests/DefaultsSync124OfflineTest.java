import net.latrox.reforging.defaultssync.DefaultsSyncEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Offline JDK 25 unit test suite verifying Companion 1.0.24 DefaultsSyncEngine:
 * - live keybind merge over disk options.txt
 * - structured EntryPlan statuses (SAFE_UPDATE, CUSTOM_DIFF, OBSOLETE_REMOVE, UP_TO_DATE)
 * - selective per-entry application + explicit custom override opt-in
 * - post-write disk verification count
 * - cfg_merge applyWhenMissing creation + css_merge surgical patch
 * - OmniWheel smart-merge preserving custom user profiles
 * - backup listing + atomic restoreBackup with pre-restore safety snapshot
 * - human-readable keybind & cfg display formatting
 */
public final class DefaultsSync124OfflineTest {
    public static void main(String[] args) throws Exception {
        // 1. Keybind display formatting
        assertEq("Alt+V", DefaultsSyncEngine.formatKeybindDisplay("key.keyboard.v:ALT"), "Alt+V format");
        assertEq("Ctrl+T", DefaultsSyncEngine.formatKeybindDisplay("key.keyboard.t:CONTROL"), "Ctrl+T format");
        assertEq("F10", DefaultsSyncEngine.formatKeybindDisplay("key.keyboard.f10"), "F10 format");
        assertEq("Unbound", DefaultsSyncEngine.formatKeybindDisplay("key.keyboard.unknown"), "Unbound format");
        assertEq("Mouse 5", DefaultsSyncEngine.formatKeybindDisplay("key.mouse.5"), "Mouse 5 format");
        assertEq("Ctrl/Cmd+Right Click", DefaultsSyncEngine.formatKeybindDisplay("key.mouse.right:CONTROL_OR_COMMAND"), "Ctrl/Cmd+Right Click");
        assertEq("Shift+,", DefaultsSyncEngine.formatKeybindDisplay("key.keyboard.comma:SHIFT"), "Shift+,");
        assertEq("Arrow (2)", DefaultsSyncEngine.formatCfgValueDisplay("radar_main_entity", "2"), "Xaero Arrow");
        assertEq("Mod A-Z", DefaultsSyncEngine.formatCfgValueDisplay("index-source", "registered"), "EMI Mod A-Z");

        Path tmp = Files.createTempDirectory("reforging-sync-124-test");
        try {
            Files.createDirectories(tmp.resolve("config"));
            Files.createDirectories(tmp.resolve("configureddefaults/config/omniwheel"));
            Files.createDirectories(tmp.resolve("configureddefaults/config/inventoryprofilesnext"));

            // Seed manifest covering all 6 kinds
            String manifest = """
                    {
                      "schemaVersion": 1,
                      "revision": 5,
                      "packVersion": "0.73.2",
                      "title": "ReForging 0.73.2 Settings",
                      "summary": "Test manifest",
                      "categories": [
                        {
                          "id": "new_keybinds",
                          "label": "New Mod Keybinds",
                          "description": "Adds missing keys without phantom Not set -> Unbound loops.",
                          "defaultSelected": true,
                          "kind": "keybind_add",
                          "entries": [
                            {
                              "key": "key.unregistered.phantom_unbound",
                              "value": "key.keyboard.unknown",
                              "expectedDefaults": ["key.keyboard.unknown"],
                              "label": "Unregistered Already Unbound"
                            }
                          ]
                        },
                        {
                          "id": "conflict_fixes",
                          "label": "Resolve keybind conflicts",
                          "description": "Fixes conflicts.",
                          "defaultSelected": true,
                          "kind": "keybind_remap",
                          "applyWhenMissing": true,
                          "entries": [
                            {
                              "key": "key.forsaken_relics.relic_screen",
                              "value": "key.keyboard.v:ALT",
                              "onlyIfCurrentIn": ["key.keyboard.unknown", "key.keyboard.k"],
                              "label": "Forsaken Relics Screen"
                            },
                            {
                              "key": "key.apotheosis.open_world_tier_select",
                              "value": "key.keyboard.f10",
                              "onlyIfCurrentIn": ["key.keyboard.unknown", "key.keyboard.t:CONTROL"],
                              "label": "Apotheosis World Tier"
                            },
                            {
                              "key": "key.custom.protected_test",
                              "value": "key.keyboard.f12",
                              "onlyIfCurrentIn": ["key.keyboard.unknown"],
                              "label": "Custom Protected Key"
                            }
                          ]
                        },
                        {
                          "id": "omniwheel_profiles",
                          "label": "ReForging OmniWheel",
                          "description": "Smart merge.",
                          "defaultSelected": true,
                          "kind": "omniwheel_merge",
                          "sourceRelativePath": "configureddefaults/config/omniwheel/profiles.json",
                          "targetRelativePath": "config/omniwheel/profiles.json",
                          "managedProfileId": "reforging_default",
                          "activateProfile": true
                        },
                        {
                          "id": "ipn_preset",
                          "label": "IPN Auto-Refill",
                          "description": "IPN preset.",
                          "defaultSelected": true,
                          "kind": "file_preset",
                          "sourceRelativePath": "configureddefaults/config/inventoryprofilesnext/inventoryprofiles.json",
                          "targetRelativePath": "config/inventoryprofilesnext/inventoryprofiles.json"
                        },
                        {
                          "id": "xaero_arrow",
                          "label": "Xaero Arrow",
                          "description": "Arrow.",
                          "defaultSelected": true,
                          "kind": "cfg_merge",
                          "applyWhenMissing": true,
                          "targetRelativePath": "config/xaero/minimap/profiles/default.cfg",
                          "entries": [
                            {"key": "radar_main_entity", "value": "2", "onlyIfCurrentIn": ["0"], "label": "Minimap Arrow"}
                          ]
                        },
                        {
                          "id": "emi_sort",
                          "label": "EMI Mod Sort",
                          "description": "Sort.",
                          "defaultSelected": true,
                          "kind": "css_merge",
                          "applyWhenMissing": true,
                          "sourceRelativePath": "configureddefaults/config/emi.css",
                          "targetRelativePath": "config/emi.css",
                          "entries": [
                            {"key": "index-source", "value": "registered", "onlyIfCurrentIn": ["creative"], "label": "EMI Sort"}
                          ]
                        }
                      ]
                    }
                    """;
            Files.writeString(tmp.resolve(DefaultsSyncEngine.MANIFEST_RELATIVE_PATH), manifest, StandardCharsets.UTF_8);

            // Seed old options.txt: relics=unknown, world_tier=Ctrl+T, custom=Alt+P (personal!)
            Files.writeString(tmp.resolve("options.txt"),
                    "key_key.forsaken_relics.relic_screen:key.keyboard.unknown\n"
                            + "key_key.apotheosis.open_world_tier_select:key.keyboard.t:CONTROL\n"
                            + "key_key.custom.protected_test:key.keyboard.p:ALT\n",
                    StandardCharsets.UTF_8);

            // Seed OmniWheel source + existing user config containing custom profile
            Files.writeString(tmp.resolve("configureddefaults/config/omniwheel/profiles.json"),
                    "{\"formatVersion\":2,\"activeProfileId\":\"reforging_default\",\"profiles\":[{\"id\":\"reforging_default\",\"wheels\":[\"v2\"]}]}\n",
                    StandardCharsets.UTF_8);
            Files.createDirectories(tmp.resolve("config/omniwheel"));
            Files.writeString(tmp.resolve("config/omniwheel/profiles.json"),
                    "{\"formatVersion\":2,\"activeProfileId\":\"reforging_default\",\"profiles\":[{\"id\":\"reforging_default\",\"wheels\":[\"v1\"]},{\"id\":\"my_custom\",\"wheels\":[\"keep\"]}]}\n",
                    StandardCharsets.UTF_8);

            // Seed IPN preset source
            Files.writeString(tmp.resolve("configureddefaults/config/inventoryprofilesnext/inventoryprofiles.json"),
                    "{\"autoRefill\":true}\n", StandardCharsets.UTF_8);

            // Seed EMI css with old creative sort; leave Xaero default.cfg MISSING to test applyWhenMissing!
            Files.writeString(tmp.resolve("config/emi.css"),
                    "#general {\n\tindex-source: creative;\n}\n", StandardCharsets.UTF_8);

            // 2. Plan with live keybinds override (verify live state wins over stale disk!)
            Map<String, String> liveKeys = Map.of("key.forsaken_relics.relic_screen", "key.keyboard.k");
            DefaultsSyncEngine.SyncPlan plan = DefaultsSyncEngine.buildPlan(tmp, liveKeys, Map.of());
            assertTrue(plan != null, "plan not null");
            assertEq(6, plan.totalApplicableChanges(), "6 safe updates (2 keys + omniwheel + ipn + xaero missing + emi)");
            assertEq(1, plan.totalCustomDiffs(), "1 custom diff protected");

            DefaultsSyncEngine.CategoryPlan nk = plan.categories().get(0);
            assertEq(0, nk.applicableCount(), "unregistered unbound key produces zero phantom diffs");
            DefaultsSyncEngine.CategoryPlan cf = plan.categories().get(1);
            assertEq(2, cf.applicableCount(), "conflict_fixes safe count");
            assertEq(1, cf.preservedCustomCount(), "conflict_fixes custom count");
            // Verify live key ("K") showed up as current display for relics!
            DefaultsSyncEngine.EntryPlan relicEp = cf.entries().stream()
                    .filter(e -> e.id().equals("key.forsaken_relics.relic_screen")).findFirst().orElseThrow();
            assertEq("K", relicEp.currentDisplay(), "live key K reflected");
            assertEq("Alt+V", relicEp.targetDisplay(), "target Alt+V");
            assertEq(DefaultsSyncEngine.EntryStatus.SAFE_UPDATE, relicEp.status(), "relic SAFE_UPDATE");

            DefaultsSyncEngine.EntryPlan customEp = cf.entries().stream()
                    .filter(e -> e.id().equals("key.custom.protected_test")).findFirst().orElseThrow();
            assertEq(DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF, customEp.status(), "custom CUSTOM_DIFF");
            assertTrue(!customEp.selectedByDefault(), "custom unchecked by default");

            // 3. Apply safe updates + explicitly opt-in to override custom key!
            Map<String, Set<String>> chosen = new LinkedHashMap<>();
            for (DefaultsSyncEngine.CategoryPlan cp : plan.categories()) {
                Set<String> ids = new LinkedHashSet<>();
                for (DefaultsSyncEngine.EntryPlan ep : cp.entries()) {
                    if (ep.isActionable()) ids.add(ep.id()); // includes custom override!
                }
                chosen.put(cp.spec().id(), ids);
            }
            DefaultsSyncEngine.ApplyResult res = DefaultsSyncEngine.applySelectedEntries(tmp, plan, chosen);
            assertTrue(res.errors().isEmpty(), "no apply errors: " + res.errors());
            assertTrue(res.warnings().isEmpty(), "no verify warnings: " + res.warnings());
            assertEq(1, res.customOverridesApplied(), "1 custom override applied");
            assertEq(7, res.verifiedOnDiskCount(), "all 7 changes verified back on disk");
            assertTrue(res.omniWheelUpdated(), "omniwheel updated");
            assertTrue(res.updatedPresetTargets().contains("config/inventoryprofilesnext/inventoryprofiles.json"), "ipn tracked");

            // Verify custom OmniWheel profile preserved!
            String mergedOw = Files.readString(tmp.resolve("config/omniwheel/profiles.json"), StandardCharsets.UTF_8);
            assertTrue(mergedOw.contains("my_custom"), "custom OmniWheel profile preserved");
            assertTrue(mergedOw.contains("\"v2\""), "managed OmniWheel profile updated");

            // Verify Xaero default.cfg created via applyWhenMissing!
            assertEq("2", DefaultsSyncEngine.readCfgEntries(tmp.resolve("config/xaero/minimap/profiles/default.cfg")).get("radar_main_entity"), "xaero created");
            assertEq("registered", DefaultsSyncEngine.readCssEntries(tmp.resolve("config/emi.css")).get("index-source"), "emi patched");

            // 4. Re-plan -> zero diffs!
            DefaultsSyncEngine.SyncPlan afterPlan = DefaultsSyncEngine.buildPlan(tmp);
            assertEq(0, afterPlan.totalApplicableChanges(), "0 safe updates after apply");
            assertEq(0, afterPlan.totalCustomDiffs(), "0 custom diffs after override");

            // 5. List backups & restore latest backup!
            List<DefaultsSyncEngine.BackupInfo> backups = DefaultsSyncEngine.listBackups(tmp);
            assertEq(1, backups.size(), "1 backup created");
            DefaultsSyncEngine.RestoreResult rest = DefaultsSyncEngine.restoreBackup(tmp, backups.get(0).directory());
            assertTrue(rest.restoredAnything(), "restored something");
            assertTrue(rest.errors().isEmpty(), "no restore errors: " + rest.errors());
            assertTrue(rest.optionsRestored(), "options.txt restored");
            assertTrue(rest.omniWheelRestored(), "omniwheel restored");
            assertTrue(rest.emiRestored(), "emi.css restored");
            assertTrue(Files.isDirectory(rest.safetyBackupDir()), "pre-restore safety backup created");

            // Confirm restored options.txt has original Alt+P custom key back & newly created files were removed (HIGH #4)!
            Map<String, String> restoredOpts = DefaultsSyncEngine.readOptionsKeybinds(tmp.resolve("options.txt"));
            assertEq("key.keyboard.p:ALT", restoredOpts.get("key.custom.protected_test"), "custom key restored");
            assertEq("key.keyboard.unknown", restoredOpts.get("key.forsaken_relics.relic_screen"), "relic key restored");
            assertEq("creative", DefaultsSyncEngine.readCssEntries(tmp.resolve("config/emi.css")).get("index-source"), "emi restored");
            assertTrue(!Files.exists(tmp.resolve("config/xaero/minimap/profiles/default.cfg")), "HIGH #4: newly created xaero default.cfg deleted on restore");
            assertTrue(!Files.exists(tmp.resolve("config/inventoryprofilesnext/inventoryprofiles.json")), "HIGH #4: newly created IPN preset deleted on restore");

            // 6. Test in-game custom value override (Xaero cycled to Dot = 1) + Backup ordering after Restore (HIGH #3)!
            DefaultsSyncEngine.SyncPlan preOverride = DefaultsSyncEngine.buildPlan(tmp);
            DefaultsSyncEngine.ApplyResult dotRes = DefaultsSyncEngine.applySelectedEntries(
                    tmp, preOverride,
                    Map.of("xaero_arrow", Set.of("radar_main_entity")),
                    Map.of("xaero_arrow", Map.of("radar_main_entity", "1")),
                    Boolean.FALSE
            );
            assertTrue(dotRes.errors().isEmpty(), "no custom value override errors");
            assertEq("1", DefaultsSyncEngine.readCfgEntries(tmp.resolve("config/xaero/minimap/profiles/default.cfg")).get("radar_main_entity"), "xaero set to Dot (1)");
            List<DefaultsSyncEngine.BackupInfo> afterSecondApply = DefaultsSyncEngine.listBackups(tmp);
            assertTrue(afterSecondApply.size() >= 3, "3 backups present (apply1, pre-restore, apply2)");
            assertEq(dotRes.backupDir().getFileName().toString(), afterSecondApply.get(0).name(), "HIGH #3: newest apply backup sorts ahead of older pre-restore");
            assertTrue(!afterSecondApply.get(0).isPreRestore(), "HIGH #3: top backup is newest apply, not pre-restore");

            // 6b. Test MEDIUM #5: CRLF JSON equality + personal IPN config classified as CUSTOM_DIFF (protected in manual mode)
            Path ipnTarget = tmp.resolve("config/inventoryprofilesnext/inventoryprofiles.json");
            Files.createDirectories(ipnTarget.getParent());
            Files.writeString(ipnTarget, "{\r\n  \"autoRefill\" : true\r\n}\r\n", StandardCharsets.UTF_8);
            DefaultsSyncEngine.SyncPlan crlfIpnPlan = DefaultsSyncEngine.buildPlan(tmp);
            DefaultsSyncEngine.EntryPlan ipnCrlfEntry = crlfIpnPlan.categories().stream()
                    .filter(c -> c.spec().id().equals("ipn_preset")).findFirst().orElseThrow().entries().get(0);
            assertEq(DefaultsSyncEngine.EntryStatus.UP_TO_DATE, ipnCrlfEntry.status(), "MEDIUM #5: CRLF/whitespace IPN JSON is UP_TO_DATE");
            Files.writeString(ipnTarget, "{\"autoRefill\":false,\"myLockedSlots\":[1,2]}\n", StandardCharsets.UTF_8);
            DefaultsSyncEngine.SyncPlan customIpnPlan = DefaultsSyncEngine.buildPlan(tmp);
            DefaultsSyncEngine.EntryPlan ipnCustomEntry = customIpnPlan.categories().stream()
                    .filter(c -> c.spec().id().equals("ipn_preset")).findFirst().orElseThrow().entries().get(0);
            assertEq(DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF, ipnCustomEntry.status(), "MEDIUM #5: personal IPN config is CUSTOM_DIFF, not SAFE_UPDATE");
            assertTrue(!ipnCustomEntry.selectedByDefault(), "MEDIUM #5: personal IPN config unchecked by default");

            // 6c. Test MEDIUM #6: missing emi.css with preset + custom override writes chosen value + disk-ok/live-drift emits appliedCfgPatches
            Path emiPreset = tmp.resolve("configureddefaults/config/emi.css");
            Files.createDirectories(emiPreset.getParent());
            Files.writeString(emiPreset, "#general {\n\tindex-source: registered;\n}\n", StandardCharsets.UTF_8);
            Files.deleteIfExists(tmp.resolve("config/emi.css"));
            DefaultsSyncEngine.SyncPlan missingEmiPlan = DefaultsSyncEngine.buildPlan(tmp);
            DefaultsSyncEngine.ApplyResult emiCustomRes = DefaultsSyncEngine.applySelectedEntries(
                    tmp, missingEmiPlan,
                    Map.of("emi_sort", Set.of("index-source")),
                    Map.of("emi_sort", Map.of("index-source", "creative")),
                    Boolean.FALSE
            );
            assertTrue(emiCustomRes.errors().isEmpty(), "MEDIUM #6: missing emi.css custom override clean");
            assertEq("creative", DefaultsSyncEngine.readCssEntries(tmp.resolve("config/emi.css")).get("index-source"),
                    "MEDIUM #6: missing emi.css copied AND patched to chosen override");
            // Now disk has 'registered' but live memory reports 'creative' -> applying must still emit appliedCfgPatches!
            Files.writeString(tmp.resolve("config/emi.css"), "#general {\n\tindex-source: registered;\n}\n", StandardCharsets.UTF_8);
            DefaultsSyncEngine.SyncPlan liveDriftPlan = DefaultsSyncEngine.buildPlan(
                    tmp, Map.of(), Map.of("config/emi.css", Map.of("index-source", "creative")));
            DefaultsSyncEngine.ApplyResult driftRes = DefaultsSyncEngine.applySelectedEntries(
                    tmp, liveDriftPlan, Map.of("emi_sort", Set.of("index-source")));
            assertTrue(driftRes.errors().isEmpty(), "MEDIUM #6: live-drift apply clean");
            assertEq("registered", driftRes.appliedCfgPatches().getOrDefault("config/emi.css", Map.of()).get("index-source"),
                    "MEDIUM #6: live-drift patch emitted even when disk already matched");

            // 6d. Test HIGH #1: failed backup MUST abort before mutating options.txt or emitting appliedKeybinds!
            Path blockedDir = Files.createTempDirectory("reforging-backup-fail-test-");
            try {
                Files.createDirectories(blockedDir.resolve("config"));
                Files.writeString(blockedDir.resolve(DefaultsSyncEngine.MANIFEST_RELATIVE_PATH), manifest, StandardCharsets.UTF_8);
                Files.writeString(blockedDir.resolve("options.txt"),
                        "key_key.forsaken_relics.relic_screen:key.keyboard.unknown\n", StandardCharsets.UTF_8);
                // Place a regular file at config/reforging-defaults-backups so creating backup dir fails!
                Files.writeString(blockedDir.resolve(DefaultsSyncEngine.BACKUPS_RELATIVE_DIR), "blocker", StandardCharsets.UTF_8);
                DefaultsSyncEngine.SyncPlan blockedPlan = DefaultsSyncEngine.buildPlan(blockedDir);
                DefaultsSyncEngine.ApplyResult blockedRes = DefaultsSyncEngine.applyAllPackDefaults(blockedDir, blockedPlan);
                assertTrue(!blockedRes.errors().isEmpty(), "HIGH #1: backup failure reported as error");
                assertTrue(!blockedRes.changedAnything(), "HIGH #1: changedAnything must be false on backup failure");
                assertTrue(blockedRes.appliedKeybinds().isEmpty(), "HIGH #1: appliedKeybinds must be empty on backup failure");
                assertEq("key.keyboard.unknown",
                        DefaultsSyncEngine.readOptionsKeybinds(blockedDir.resolve("options.txt")).get("key.forsaken_relics.relic_screen"),
                        "HIGH #1: options.txt untouched on backup failure");
            } finally {
                try (var w = Files.walk(blockedDir)) {
                    w.sorted((a, b) -> b.compareTo(a)).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} });
                }
            }

            // 6e. Test PARTIAL #4 (Codex regression): newly created default.cfg EDITED by player after apply MUST NOT be deleted on restore!
            Path editedCfg = tmp.resolve("config/xaero/minimap/profiles/default.cfg");
            assertTrue(Files.isRegularFile(editedCfg), "default.cfg exists from dotRes apply");
            Files.writeString(editedCfg, Files.readString(editedCfg, StandardCharsets.UTF_8) + "my_personal_key = 99\n", StandardCharsets.UTF_8);
            DefaultsSyncEngine.RestoreResult conflictRest = DefaultsSyncEngine.restoreBackup(tmp, dotRes.backupDir());
            assertTrue(Files.isRegularFile(editedCfg), "PARTIAL #4: user-edited newly-created default.cfg MUST remain on disk");
            assertTrue(Files.readString(editedCfg, StandardCharsets.UTF_8).contains("my_personal_key = 99"),
                    "PARTIAL #4: user's personal edit preserved intact");
            assertTrue(!conflictRest.errors().isEmpty(), "PARTIAL #4: conflict reported in restore errors");

            // 6f. Test staging directory exclusion: hidden .staging-* dir is never listed as a valid backup
            Path fakeStaging = tmp.resolve(DefaultsSyncEngine.BACKUPS_RELATIVE_DIR).resolve(".staging-20991231-235959");
            Files.createDirectories(fakeStaging);
            Files.writeString(fakeStaging.resolve("options.txt"), "partial\n", StandardCharsets.UTF_8);
            for (DefaultsSyncEngine.BackupInfo bi : DefaultsSyncEngine.listBackups(tmp)) {
                assertTrue(!bi.name().startsWith("."), "staging dir excluded from listBackups: " + bi.name());
            }

            // 6g. Test PARTIAL #6 (deferred state persistence) + PARTIAL #10 (startup state write failure surfaced)
            DefaultsSyncEngine.saveState(tmp, 3, "applied", false);
            DefaultsSyncEngine.ApplyResult deferredRes = DefaultsSyncEngine.applyAllPackDefaults(tmp, DefaultsSyncEngine.buildPlan(tmp), false);
            assertTrue(deferredRes.errors().isEmpty(), "PARTIAL #6: deferred apply succeeded on disk");
            assertEq(3, DefaultsSyncEngine.loadState(tmp).reviewedRevision(), "PARTIAL #6: reviewedRevision stays 3 until live reload verified");

            Path stateFailDir = Files.createTempDirectory("reforging-state-fail-test-");
            try {
                Files.createDirectories(stateFailDir.resolve("config"));
                Files.writeString(stateFailDir.resolve(DefaultsSyncEngine.MANIFEST_RELATIVE_PATH), manifest, StandardCharsets.UTF_8);
                // Make state file path a directory so saveState fails!
                Files.createDirectories(stateFailDir.resolve(DefaultsSyncEngine.STATE_RELATIVE_PATH));
                // Fresh/no-diff options + configs so evaluateStartup hits auto_synced_fresh -> saveState MUST surface error!
                Files.writeString(stateFailDir.resolve("options.txt"),
                        "key_key.forsaken_relics.relic_screen:key.keyboard.v:ALT\n"
                                + "key_key.apotheosis.open_world_tier_select:key.keyboard.f10\n"
                                + "key_key.custom.protected_test:key.keyboard.p:ALT\n",
                        StandardCharsets.UTF_8);
                Files.createDirectories(stateFailDir.resolve("config/xaero/minimap/profiles"));
                Files.writeString(stateFailDir.resolve("config/xaero/minimap/profiles/default.cfg"),
                        "radar_main_entity = 2\n", StandardCharsets.UTF_8);
                Files.writeString(stateFailDir.resolve("config/emi.css"),
                        "#general {\n\tindex-source: registered;\n}\n", StandardCharsets.UTF_8);
                DefaultsSyncEngine.StartupDecision failDec = DefaultsSyncEngine.evaluateStartup(stateFailDir, Map.of(), Map.of(), true);
                assertEq(DefaultsSyncEngine.StartupAction.AUTO_APPLIED, failDec.action(), "PARTIAL #10: state save failure surfaced instead of NONE");
                assertTrue(failDec.autoApplyResult() != null && !failDec.autoApplyResult().errors().isEmpty(),
                        "PARTIAL #10: error detail populated on state save failure");
            } finally {
                try (var w = Files.walk(stateFailDir)) {
                    w.sorted((a, b) -> b.compareTo(a)).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} });
                }
            }

            // 7. Test strictly-once-per-revision startup prompt + Auto-Sync on next revision (Rev 5 -> Rev 6)
            String rev5SyncManifest = """
                    {
                      "schemaVersion": 1,
                      "revision": 5,
                      "packVersion": "0.73.2",
                      "title": "ReForging 0.73.2",
                      "summary": "Rev 5 test",
                      "categories": [
                        {
                          "id": "keybinds",
                          "label": "Keybinds",
                          "detailTitle": "Keybinds — Pack Defaults",
                          "description": "Unified keybind_sync",
                          "defaultSelected": true,
                          "kind": "keybind_sync",
                          "applyWhenMissing": true,
                          "addedInRevision": 5,
                          "entries": [
                            {
                              "key": "key.old.rev3",
                              "value": "key.keyboard.unknown",
                              "mode": "remap",
                              "onlyIfCurrentIn": ["key.keyboard.l"],
                              "label": "Old Rev 3 Bind",
                              "addedInRevision": 3,
                              "defaultSelected": true
                            },
                            {
                              "key": "key.new.rev5",
                              "value": "key.keyboard.f10",
                              "mode": "remap",
                              "onlyIfCurrentIn": ["key.keyboard.t:CONTROL"],
                              "label": "New Rev 5 World Tier",
                              "addedInRevision": 5,
                              "defaultSelected": true
                            }
                          ]
                        }
                      ]
                    }
                    """;
            Files.writeString(tmp.resolve(DefaultsSyncEngine.MANIFEST_RELATIVE_PATH), rev5SyncManifest, StandardCharsets.UTF_8);
            Files.writeString(tmp.resolve("options.txt"),
                    "key_key.old.rev3:key.keyboard.l\nkey_key.new.rev5:key.keyboard.t:CONTROL\n",
                    StandardCharsets.UTF_8);
            DefaultsSyncEngine.saveState(tmp, 4, "applied", false);

            DefaultsSyncEngine.StartupDecision d1 = DefaultsSyncEngine.evaluateStartup(tmp, Map.of(), Map.of());
            assertEq(DefaultsSyncEngine.StartupAction.SHOW_PROMPT, d1.action(), "Rev 4->5 shows prompt once");
            assertEq(1, d1.plan().newDiffsSince(4), "only 1 new Rev-5 diff counted (old Rev-3 excluded from new count)");

            // Dismissing via Keep Mine guarantees second startup on same Rev 5 does NOT re-prompt!
            DefaultsSyncEngine.markKeptExisting(tmp, 5);
            DefaultsSyncEngine.StartupDecision d2 = DefaultsSyncEngine.evaluateStartup(tmp, Map.of(), Map.of());
            assertEq(DefaultsSyncEngine.StartupAction.NONE, d2.action(), "same Rev 5 never prompts twice");

            // Enabling Auto-Sync via applyAllPackDefaults applies ALL pack defaults & auto-syncs future Rev 6 silently!
            DefaultsSyncEngine.ApplyResult allRes = DefaultsSyncEngine.applyAllPackDefaults(tmp, DefaultsSyncEngine.buildPlan(tmp));
            assertTrue(allRes.errors().isEmpty(), "applyAllPackDefaults clean");
            assertTrue(DefaultsSyncEngine.loadState(tmp).autoApplyPackDefaults(), "autoApplyPackDefaults persisted true");
            assertEq("key.keyboard.f10", DefaultsSyncEngine.readOptionsKeybinds(tmp.resolve("options.txt")).get("key.new.rev5"), "Rev 5 applied");
            assertEq("key.keyboard.unknown", DefaultsSyncEngine.readOptionsKeybinds(tmp.resolve("options.txt")).get("key.old.rev3"), "Rev 3 pack default applied");

            // Simulate future pack update to Rev 6!
            String rev6Manifest = rev5SyncManifest
                    .replace("\"revision\": 5", "\"revision\": 6")
                    .replace("\"key.keyboard.f10\"", "\"key.keyboard.f9\"")
                    .replace("\"key.keyboard.t:CONTROL\"", "\"key.keyboard.f10\"")
                    .replace("\"addedInRevision\": 5", "\"addedInRevision\": 6");
            Files.writeString(tmp.resolve(DefaultsSyncEngine.MANIFEST_RELATIVE_PATH), rev6Manifest, StandardCharsets.UTF_8);
            DefaultsSyncEngine.StartupDecision dAuto = DefaultsSyncEngine.evaluateStartup(tmp, Map.of(), Map.of());
            assertEq(DefaultsSyncEngine.StartupAction.AUTO_APPLIED, dAuto.action(), "Rev 6 auto-applied without popup");
            assertEq("key.keyboard.f9", DefaultsSyncEngine.readOptionsKeybinds(tmp.resolve("options.txt")).get("key.new.rev5"), "Rev 6 key written");
            assertEq(6, DefaultsSyncEngine.loadState(tmp).reviewedRevision(), "Rev 6 marked reviewed");
            DefaultsSyncEngine.StartupDecision dAutoAgain = DefaultsSyncEngine.evaluateStartup(tmp, Map.of(), Map.of());
            assertEq(DefaultsSyncEngine.StartupAction.NONE, dAutoAgain.action(), "Rev 6 second boot is NONE");

            // 8. Verify TravelersBackpackCuriosHandler event priority annotations (HIGH pickup before upstream NORMAL fallback, NORMAL placement)
            Class<?> tbHandler = Class.forName("net.latrox.reforging.tbcompat.TravelersBackpackCuriosHandler");
            var pickupMethod = tbHandler.getDeclaredMethod("onRightClickPlacedBackpack",
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class);
            var pickupSub = pickupMethod.getAnnotation(net.neoforged.bus.api.SubscribeEvent.class);
            assertTrue(pickupSub != null && pickupSub.priority() == net.neoforged.bus.api.EventPriority.HIGH,
                    "TB Curios pickup handler runs at EventPriority.HIGH before upstream NORMAL hand fallback");
            var placeMethod = tbHandler.getDeclaredMethod("onRightClickGroundPlace",
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class);
            var placeSub = placeMethod.getAnnotation(net.neoforged.bus.api.SubscribeEvent.class);
            assertTrue(placeSub != null && placeSub.priority() == net.neoforged.bus.api.EventPriority.NORMAL,
                    "TB Curios ground placement handler runs at EventPriority.NORMAL");
            var hasPlayersUsing = tbHandler.getDeclaredMethod("hasPlayersUsing",
                    com.tiviacz.travelersbackpack.inventory.BackpackWrapper.class);
            hasPlayersUsing.setAccessible(true);
            assertTrue(Boolean.TRUE.equals(hasPlayersUsing.invoke(null, new Object[]{null})),
                    "TB Curios hasPlayersUsing(null) fails closed");

            System.out.println("PASS: DefaultsSync124OfflineTest (all assertions incl. keybind_sync, once-per-rev, auto-sync, custom value override, and TB Curios HIGH-priority pickup verified)");
        } finally {
            try (var walk = Files.walk(tmp)) {
                walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            }
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void assertEq(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("FAIL (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }
}
