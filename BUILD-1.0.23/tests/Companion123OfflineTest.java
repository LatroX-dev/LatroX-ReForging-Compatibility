import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.latrox.reforging.defaultssync.DefaultsSyncEngine;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Comprehensive offline verification for Companion 1.0.23 DefaultsSyncEngine (Revision 3),
 * including surgical cfg_merge for Xaero's Minimap player Arrow, fresh install silence,
 * custom-setting preservation, backup fidelity, idempotency, and Xaero API signature verification.
 */
public final class Companion123OfflineTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
        passed++;
    }

    public static void main(String[] args) throws Exception {
        Path packDir = Path.of(args[0]).toAbsolutePath();
        Path manifestSrc = packDir.resolve("config/reforging-defaults-manifest.json");
        Path defaultOptsSrc = packDir.resolve("configureddefaults/options.txt");
        Path defaultOmniSrc = packDir.resolve("configureddefaults/config/omniwheel/profiles.json");
        Path defaultIpnSrc = packDir.resolve("configureddefaults/config/inventoryprofilesnext/inventoryprofiles.json");
        Path defaultXaeroSrc = packDir.resolve("configureddefaults/config/xaero/minimap/profiles/default.cfg");
        Path defaultEmiSrc = packDir.resolve("configureddefaults/config/emi.css");

        // TEST 1: Fresh 0.73.0 install -> ZERO startup popup, silently records revision 4!
        Path fresh = Files.createTempDirectory("reforging-sync123-fresh-");
        seedPackFiles(fresh, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        Files.copy(defaultOptsSrc, fresh.resolve("options.txt"));
        Files.createDirectories(fresh.resolve("config/omniwheel"));
        Files.copy(defaultOmniSrc, fresh.resolve("config/omniwheel/profiles.json"));
        Files.createDirectories(fresh.resolve("config/inventoryprofilesnext"));
        Files.copy(defaultIpnSrc, fresh.resolve("config/inventoryprofilesnext/inventoryprofiles.json"));
        Files.createDirectories(fresh.resolve("config/xaero/minimap/profiles"));
        Files.copy(defaultXaeroSrc, fresh.resolve("config/xaero/minimap/profiles/default.cfg"));
        Files.copy(defaultEmiSrc, fresh.resolve("config/emi.css"));

        DefaultsSyncEngine.SyncPlan freshPrompt = DefaultsSyncEngine.checkStartupPrompt(fresh);
        check(freshPrompt == null, "Fresh 0.73.0 install must NOT show startup popup");
        DefaultsSyncEngine.SyncState freshState = DefaultsSyncEngine.loadState(fresh);
        check(freshState.reviewedRevision() == 4, "Fresh install must silently record revision 4 (got " + freshState.reviewedRevision() + ")");
        check("auto_synced_fresh".equals(freshState.lastAction()), "Fresh install action must be auto_synced_fresh");

        // TEST 2: Existing 0.72.0 player (already applied Rev 2, Xaero radar_main_entity=0 + EMI creative + custom prefs)
        Path up0720 = Files.createTempDirectory("reforging-sync123-0720-");
        seedPackFiles(up0720, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        Files.copy(defaultOptsSrc, up0720.resolve("options.txt"));
        Files.createDirectories(up0720.resolve("config/omniwheel"));
        Files.copy(defaultOmniSrc, up0720.resolve("config/omniwheel/profiles.json"));
        Files.createDirectories(up0720.resolve("config/inventoryprofilesnext"));
        Files.copy(defaultIpnSrc, up0720.resolve("config/inventoryprofilesnext/inventoryprofiles.json"));
        DefaultsSyncEngine.saveState(up0720, 2, "applied");

        Path xaeroCfg = up0720.resolve("config/xaero/minimap/profiles/default.cfg");
        Files.createDirectories(xaeroCfg.getParent());
        String customXaero = String.join("\n", List.of(
                "############",
                "## Client Config Profile \"default\"",
                "##",
                "",
                "profile_name = Default",
                "radar_main_entity = 0",
                "minimap_size = 180",
                "minimap_zoom = 3",
                "minimap_north_locked = true",
                "ftbxaerocompat_minimap_claims = true"
        )) + "\n";
        Files.writeString(xaeroCfg, customXaero, StandardCharsets.UTF_8);

        Path emiCss = up0720.resolve("config/emi.css");
        String customEmi = String.join("\n", List.of(
                "/** EMI Config */",
                "#general {",
                "\tenabled: true;",
                "\tindex-source: creative;",
                "\tcheat-mode: true;",
                "}",
                "#ui {",
                "\tleft-sidebar-pages: favorites;",
                "\tright-sidebar-size: 10, 80;",
                "}"
        )) + "\n";
        Files.writeString(emiCss, customEmi, StandardCharsets.UTF_8);

        DefaultsSyncEngine.SyncPlan p0720 = DefaultsSyncEngine.checkStartupPrompt(up0720);
        check(p0720 != null, "Existing 0.72.0 player MUST see Rev 4 startup prompt");
        check(p0720.defaultSelectedApplicableChanges() == 2,
                "Expected 2 default-selected changes (Xaero arrow + EMI mod sort), got " + p0720.defaultSelectedApplicableChanges());
        var xaeroCat = p0720.categories().stream()
                .filter(c -> c.spec().id().equals("xaero_minimap_arrow")).findFirst().orElseThrow();
        check(xaeroCat.applicableCount() == 1, "xaero_minimap_arrow must report 1 change");
        check("2".equals(xaeroCat.cfgChanges().get("radar_main_entity")), "Must schedule radar_main_entity=2");
        var emiCat = p0720.categories().stream()
                .filter(c -> c.spec().id().equals("emi_mod_sort")).findFirst().orElseThrow();
        check(emiCat.applicableCount() == 1, "emi_mod_sort must report 1 change");
        check("registered".equals(emiCat.cfgChanges().get("index-source")), "Must schedule index-source=registered");

        DefaultsSyncEngine.ApplyResult res0720 = DefaultsSyncEngine.applySelected(
                up0720, p0720, Set.of("xaero_minimap_arrow", "emi_mod_sort"));
        check(res0720.errors().isEmpty(), "Apply must have zero errors: " + res0720.errors());
        check(res0720.changedAnything(), "Apply must report changedAnything=true");
        check(res0720.appliedChanges() == 2, "Apply must report appliedChanges=2");
        check(res0720.backupDir() != null
                        && Files.isRegularFile(res0720.backupDir().resolve("config/xaero/minimap/profiles/default.cfg"))
                        && Files.isRegularFile(res0720.backupDir().resolve("config/emi.css")),
                "Backups of default.cfg and emi.css must exist");
        check(customXaero.equals(Files.readString(
                        res0720.backupDir().resolve("config/xaero/minimap/profiles/default.cfg"), StandardCharsets.UTF_8)),
                "Backed up default.cfg must match original byte-for-byte");
        check(customEmi.equals(Files.readString(
                        res0720.backupDir().resolve("config/emi.css"), StandardCharsets.UTF_8)),
                "Backed up emi.css must match original byte-for-byte");
        check("2".equals(res0720.appliedCfgPatches()
                        .getOrDefault("config/xaero/minimap/profiles/default.cfg", Map.of())
                        .get("radar_main_entity")),
                "ApplyResult must expose appliedCfgPatches for live Xaero sync");
        check("registered".equals(res0720.appliedCfgPatches()
                        .getOrDefault("config/emi.css", Map.of())
                        .get("index-source")),
                "ApplyResult must expose appliedCfgPatches for live EMI sync");

        Map<String, String> patchedEmi = DefaultsSyncEngine.readCssEntries(emiCss);
        check("registered".equals(patchedEmi.get("index-source")), "EMI index-source must now be registered");
        check("true".equals(patchedEmi.get("cheat-mode")), "Custom EMI cheat-mode=true must be preserved");
        check("favorites".equals(patchedEmi.get("left-sidebar-pages")), "Custom EMI favorites sidebar must be preserved");
        check("10, 80".equals(patchedEmi.get("right-sidebar-size")), "Custom EMI sidebar size must be preserved");

        String patchedXaeroText = Files.readString(xaeroCfg, StandardCharsets.UTF_8);
        Map<String, String> patchedEntries = DefaultsSyncEngine.readCfgEntries(xaeroCfg);
        check("2".equals(patchedEntries.get("radar_main_entity")), "radar_main_entity must now be 2");
        check("180".equals(patchedEntries.get("minimap_size")), "Custom minimap_size=180 must be preserved");
        check("3".equals(patchedEntries.get("minimap_zoom")), "Custom minimap_zoom=3 must be preserved");
        check("true".equals(patchedEntries.get("minimap_north_locked")), "Custom minimap_north_locked=true must be preserved");
        check("true".equals(patchedEntries.get("ftbxaerocompat_minimap_claims")), "ftbxaerocompat_minimap_claims must be preserved");
        check(patchedXaeroText.contains("## Client Config Profile \"default\""), "Header comments must be preserved");

        // Idempotency after Rev 4 apply
        check(DefaultsSyncEngine.checkStartupPrompt(up0720) == null, "Prompt must not reappear after Rev 4 apply");
        var reXaeroCat = DefaultsSyncEngine.buildPlan(up0720).categories().stream()
                .filter(c -> c.spec().id().equals("xaero_minimap_arrow")).findFirst().orElseThrow();
        check(!reXaeroCat.hasChanges(), "xaero_minimap_arrow must report 0 changes after applying");
        var reEmiCat = DefaultsSyncEngine.buildPlan(up0720).categories().stream()
                .filter(c -> c.spec().id().equals("emi_mod_sort")).findFirst().orElseThrow();
        check(!reEmiCat.hasChanges(), "emi_mod_sort must report 0 changes after applying");

        // TEST 3: Custom radar_main_entity = 1 (Dot) MUST be preserved untouched!
        Path customDot = Files.createTempDirectory("reforging-sync123-dot-");
        seedPackFiles(customDot, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        Files.copy(defaultOptsSrc, customDot.resolve("options.txt"));
        Files.createDirectories(customDot.resolve("config/omniwheel"));
        Files.copy(defaultOmniSrc, customDot.resolve("config/omniwheel/profiles.json"));
        Files.createDirectories(customDot.resolve("config/inventoryprofilesnext"));
        Files.copy(defaultIpnSrc, customDot.resolve("config/inventoryprofilesnext/inventoryprofiles.json"));
        Path dotCfg = customDot.resolve("config/xaero/minimap/profiles/default.cfg");
        Files.createDirectories(dotCfg.getParent());
        Files.writeString(dotCfg, "profile_name = Default\nradar_main_entity = 1\n", StandardCharsets.UTF_8);

        var dotPlan = DefaultsSyncEngine.buildPlan(customDot);
        var dotCat = dotPlan.categories().stream()
                .filter(c -> c.spec().id().equals("xaero_minimap_arrow")).findFirst().orElseThrow();
        check(dotCat.applicableCount() == 0, "Custom radar_main_entity=1 must NOT be overwritten");
        check(dotCat.preservedCustomCount() == 1, "Custom radar_main_entity=1 must be counted as preserved");

        // TEST 4: Missing default.cfg file must NOT create a broken 1-line partial config!
        Path noXaero = Files.createTempDirectory("reforging-sync123-noxaero-");
        seedPackFiles(noXaero, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        Files.copy(defaultOptsSrc, noXaero.resolve("options.txt"));
        var noXaeroCat = DefaultsSyncEngine.buildPlan(noXaero).categories().stream()
                .filter(c -> c.spec().id().equals("xaero_minimap_arrow")).findFirst().orElseThrow();
        check(noXaeroCat.applicableCount() == 0, "Missing default.cfg must not schedule partial file creation");
        check(!Files.exists(noXaero.resolve("config/xaero/minimap/profiles/default.cfg")), "Must not create partial default.cfg");

        // TEST 5: Existing default.cfg missing radar_main_entity line -> appended cleanly via applyWhenMissing=true
        Path missingKey = Files.createTempDirectory("reforging-sync123-misskey-");
        seedPackFiles(missingKey, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        Path mkCfg = missingKey.resolve("config/xaero/minimap/profiles/default.cfg");
        Files.createDirectories(mkCfg.getParent());
        Files.writeString(mkCfg, "profile_name = Default\nminimap_zoom = 2\n", StandardCharsets.UTF_8);
        var mkPlan = DefaultsSyncEngine.buildPlan(missingKey);
        var mkCat = mkPlan.categories().stream()
                .filter(c -> c.spec().id().equals("xaero_minimap_arrow")).findFirst().orElseThrow();
        check(mkCat.applicableCount() == 1, "Missing radar_main_entity key inside existing file should append 2");
        var mkRes = DefaultsSyncEngine.applySelected(missingKey, mkPlan, Set.of("xaero_minimap_arrow"));
        check(mkRes.errors().isEmpty() && mkRes.appliedChanges() == 1, "Appending missing key must succeed");
        check("2".equals(DefaultsSyncEngine.readCfgEntries(mkCfg).get("radar_main_entity")), "Appended radar_main_entity must be 2");
        check("2".equals(DefaultsSyncEngine.readCfgEntries(mkCfg).get("minimap_zoom")), "Existing minimap_zoom preserved");

        // TEST 6: Full 0.71.0 -> 0.73.0 upgrade (keybinds + OmniWheel merge + IPN + Xaero Arrow + EMI Mod Sort together!)
        Path up0710 = Files.createTempDirectory("reforging-sync123-0710-");
        seedPackFiles(up0710, manifestSrc, defaultOmniSrc, defaultIpnSrc, defaultEmiSrc);
        String oldOpts = String.join("\n", List.of(
                "version:4790",
                "key_key.toolpouch.bind_slot_toggle:key.keyboard.semicolon",
                "key_key.puffish_skills.open:key.keyboard.k",
                "key_key.apotheosis.compare_equipment:key.keyboard.left.shift",
                "key_tooltipoverhaul.binds.pin_tooltip:key.keyboard.p:ALT",
                "key_key.corpse.death_history:key.keyboard.u:ALT"
        )) + "\n";
        Files.writeString(up0710.resolve("options.txt"), oldOpts, StandardCharsets.UTF_8);
        Path omni71 = up0710.resolve("config/omniwheel/profiles.json");
        Files.createDirectories(omni71.getParent());
        Files.writeString(omni71, """
                {
                  "formatVersion": 2,
                  "activeProfileId": "default",
                  "profiles": [
                    { "id": "default", "displayName": "Default", "rootWheelId": "vanilla_main", "wheels": [] },
                    { "id": "user_custom", "displayName": "My Wheel", "rootWheelId": "custom_root", "wheels": [] }
                  ]
                }
                """, StandardCharsets.UTF_8);
        Path xaero71 = up0710.resolve("config/xaero/minimap/profiles/default.cfg");
        Files.createDirectories(xaero71.getParent());
        Files.writeString(xaero71, "profile_name = Default\nradar_main_entity = 0\nminimap_shape = 1\n", StandardCharsets.UTF_8);

        var p0710 = DefaultsSyncEngine.checkStartupPrompt(up0710);
        check(p0710 != null, "0.71.0 -> 0.72.1 upgrade must open prompt");
        var res0710 = DefaultsSyncEngine.applySelected(
                up0710,
                p0710,
                Set.of("new_keybinds", "conflict_fixes", "omniwheel_profiles", "ipn_auto_refill", "xaero_minimap_arrow")
        );
        check(res0710.errors().isEmpty(), "Full 0.71.0 -> 0.72.1 apply must have zero errors: " + res0710.errors());
        Map<String, String> after71 = DefaultsSyncEngine.readOptionsKeybinds(up0710.resolve("options.txt"));
        check("key.keyboard.semicolon".equals(after71.get("key.toolpouch.bind_slot_toggle")), "Custom keybind preserved");
        check("key.keyboard.k:ALT".equals(after71.get("key.puffish_skills.open")), "Puffish Skill Tree moved to Alt+K");
        check("key.keyboard.unknown".equals(after71.get("key.apotheosis.compare_equipment")), "Apotheosis compare unbound");
        check("key.keyboard.f8".equals(after71.get("tooltipoverhaul.binds.pin_tooltip")), "Tooltip pin migrated Alt+P -> F8");
        check("key.keyboard.u:ALT".equals(after71.get("key.corpse.death_history")), "Unchecked optional wheel_cleanup untouched");
        check("2".equals(DefaultsSyncEngine.readCfgEntries(xaero71).get("radar_main_entity")), "Xaero arrow updated to 2");
        check("1".equals(DefaultsSyncEngine.readCfgEntries(xaero71).get("minimap_shape")), "Custom minimap_shape=1 preserved");
        JsonObject omniAfter = JsonParser.parseString(Files.readString(omni71, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray profiles = omniAfter.getAsJsonArray("profiles");
        check(profiles.size() == 3, "OmniWheel must retain default + user_custom + reforging_default");

        // TEST 7: Verify Xaero reflection targets exist on real XaeroMinimap + XaeroLib JARs (if passed via classpath)
        if (args.length > 1 && "verify-xaero-api".equals(args[1])) {
            Class<?> hudMod = Class.forName("xaero.common.HudMod", false, Companion123OfflineTest.class.getClassLoader());
            check(hudMod.getField("INSTANCE") != null, "HudMod.INSTANCE field exists");
            check(hudMod.getMethod("getHudConfigs") != null, "HudMod.getHudConfigs() exists");
            Class<?> channel = Class.forName("xaero.lib.common.config.channel.ConfigChannel", false, Companion123OfflineTest.class.getClassLoader());
            check(channel.getMethod("getConfigOptionManager") != null, "ConfigChannel.getConfigOptionManager() exists");
            check(channel.getMethod("getClientConfigManager") != null, "ConfigChannel.getClientConfigManager() exists");
            check(channel.getMethod("getClientConfigProfileIO") != null, "ConfigChannel.getClientConfigProfileIO() exists");
            Class<?> optMgr = Class.forName("xaero.lib.common.config.option.ConfigOptionManager", false, Companion123OfflineTest.class.getClassLoader());
            check(optMgr.getMethod("get", String.class) != null, "ConfigOptionManager.get(String) exists");
            Class<?> opt = Class.forName("xaero.lib.common.config.option.ConfigOption", false, Companion123OfflineTest.class.getClassLoader());
            check(opt.getMethod("getDefaultValue") != null, "ConfigOption.getDefaultValue() exists");
            Class<?> ccm = Class.forName("xaero.lib.client.config.ClientConfigManager", false, Companion123OfflineTest.class.getClassLoader());
            check(ccm.getMethod("getCurrentProfile") != null, "ClientConfigManager.getCurrentProfile() exists");
            check(ccm.getMethod("getProfileManager") != null, "ClientConfigManager.getProfileManager() exists");
            Class<?> prof = Class.forName("xaero.lib.common.config.profile.ConfigProfile", false, Companion123OfflineTest.class.getClassLoader());
            check(prof.getMethod("getId") != null, "ConfigProfile.getId() exists");
            boolean hasSet2 = false;
            for (Method m : prof.getMethods()) {
                if ("set".equals(m.getName()) && m.getParameterCount() == 2) hasSet2 = true;
            }
            check(hasSet2, "ConfigProfile.set(ConfigOption, Object) exists");
            Class<?> io = Class.forName("xaero.lib.common.config.profile.io.ConfigProfileManagerIO", false, Companion123OfflineTest.class.getClassLoader());
            boolean hasSave1 = false;
            for (Method m : io.getMethods()) {
                if ("save".equals(m.getName()) && m.getParameterCount() == 1) hasSave1 = true;
            }
            check(hasSave1, "ConfigProfileManagerIO.save(ConfigProfile) exists");
        }

        System.out.println("Companion123OfflineTest: " + passed + "/" + passed + " PASS");
    }

    private static void seedPackFiles(Path dir, Path manifestSrc, Path omniSrc, Path ipnSrc, Path emiSrc) throws Exception {
        Files.createDirectories(dir.resolve("config"));
        Files.copy(manifestSrc, dir.resolve("config/reforging-defaults-manifest.json"));
        Files.createDirectories(dir.resolve("configureddefaults/config/omniwheel"));
        Files.copy(omniSrc, dir.resolve("configureddefaults/config/omniwheel/profiles.json"));
        Files.createDirectories(dir.resolve("configureddefaults/config/inventoryprofilesnext"));
        Files.copy(ipnSrc, dir.resolve("configureddefaults/config/inventoryprofilesnext/inventoryprofiles.json"));
        Files.copy(emiSrc, dir.resolve("configureddefaults/config/emi.css"));
    }
}
