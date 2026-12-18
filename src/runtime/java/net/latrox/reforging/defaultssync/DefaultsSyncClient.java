package net.latrox.reforging.defaultssync;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Client-only NeoForge entry point for ReForging Pack Settings Manager (Companion 1.0.24+).
 *
 * <p>Hooks:
 * <ul>
 *   <li>One-time {@link TitleScreen} upgrade prompt (only when upgrading with real safe updates; never on fresh installs).</li>
 *   <li>"Pack Settings" button with live pending counter on both {@link OptionsScreen} and {@link KeyBindsScreen}.</li>
 *   <li>Client commands {@code /reforging defaults} and {@code /reforging-settings}.</li>
 *   <li>Guarded live in-memory reloads for Minecraft keybinds, Keybind Atlas, OmniWheel, IPN, Xaero's Minimap, and PF-EMI.</li>
 * </ul>
 */
@Mod(value = DefaultsSyncClient.MOD_ID, dist = Dist.CLIENT)
public final class DefaultsSyncClient {
    public static final String MOD_ID = "reforging_defaults_sync";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static boolean startupPromptChecked = false;

    public record LiveSyncReport(
            int liveKeybindsVerified,
            int liveKeybindsRequested,
            List<String> reloadedSubsystems,
            List<String> liveWarnings
    ) {}

    public DefaultsSyncClient() {
        NeoForge.EVENT_BUS.addListener(DefaultsSyncClient::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(DefaultsSyncClient::onScreenInitPost);
        NeoForge.EVENT_BUS.addListener(DefaultsSyncClient::onRegisterClientCommands);
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        if (startupPromptChecked) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getOverlay() != null) {
            return;
        }
        if (!(mc.screen instanceof TitleScreen titleScreen)) {
            return;
        }
        startupPromptChecked = true;
        if (Boolean.getBoolean("reforging.qa.skipDefaultsSync")) {
            return;
        }
        try {
            Path gameDir = FMLPaths.GAMEDIR.get();
            DefaultsSyncEngine.StartupDecision decision = DefaultsSyncEngine.evaluateStartup(
                    gameDir, captureLiveKeybinds(), captureLiveCfgValues(), true);
            if (decision.action() == DefaultsSyncEngine.StartupAction.AUTO_APPLIED
                    && decision.autoApplyResult() != null) {
                DefaultsSyncEngine.ApplyResult applied = decision.autoApplyResult();
                if (!applied.errors().isEmpty()) {
                    if (applied.changedAnything()) {
                        applyLiveChanges(gameDir, applied);
                    }
                    LOGGER.error("[ReForging DefaultsSync] Auto-Sync encountered error(s): {}",
                            String.join("; ", applied.errors()));
                    DefaultsSyncEngine.SyncPlan fallbackPlan = buildLivePlan(gameDir);
                    if (fallbackPlan == null) fallbackPlan = decision.plan();
                    if (fallbackPlan != null) {
                        DefaultsSyncScreen screen = new DefaultsSyncScreen(titleScreen, gameDir, fallbackPlan, true);
                        screen.setInitialError("Auto-Sync failed: " + String.join("; ", applied.errors()));
                        mc.setScreen(screen);
                    }
                } else {
                    LiveSyncReport live = applyLiveChanges(gameDir, applied);
                    boolean hasLiveWarn = !applied.warnings().isEmpty() || !live.liveWarnings().isEmpty();
                    if (hasLiveWarn) {
                        List<String> allWarns = new ArrayList<>();
                        allWarns.addAll(applied.warnings());
                        allWarns.addAll(live.liveWarnings());
                        LOGGER.warn("[ReForging DefaultsSync] Auto-Sync completed on disk with live warning(s) (revision left open for retry): {}",
                                String.join("; ", allWarns));
                        DefaultsSyncEngine.SyncPlan retryPlan = buildLivePlan(gameDir);
                        if (retryPlan == null) retryPlan = decision.plan();
                        if (retryPlan != null) {
                            DefaultsSyncScreen screen = new DefaultsSyncScreen(titleScreen, gameDir, retryPlan, true);
                            screen.setInitialError("Auto-Sync warning (live reload incomplete): " + String.join("; ", allWarns));
                            mc.setScreen(screen);
                        }
                    } else if (decision.plan() != null) {
                        try {
                            DefaultsSyncEngine.saveState(
                                    gameDir,
                                    decision.plan().manifest().revision(),
                                    "auto_applied_pack_defaults",
                                    true
                            );
                            LOGGER.info("[ReForging DefaultsSync] Auto-applied {} pack defaults for revision {} (live: {})",
                                    applied.appliedChanges(),
                                    decision.plan().manifest().revision(),
                                    String.join(", ", live.reloadedSubsystems()));
                        } catch (Exception saveEx) {
                            LOGGER.error("[ReForging DefaultsSync] Auto-Sync applied but could not save state: {}", saveEx.toString());
                            DefaultsSyncEngine.SyncPlan retryPlan = buildLivePlan(gameDir);
                            if (retryPlan == null) retryPlan = decision.plan();
                            DefaultsSyncScreen screen = new DefaultsSyncScreen(titleScreen, gameDir, retryPlan, true);
                            screen.setInitialError("Auto-Sync applied, but saving state failed: " + saveEx.getMessage());
                            mc.setScreen(screen);
                        }
                    }
                }
            } else if (decision.action() == DefaultsSyncEngine.StartupAction.SHOW_PROMPT
                    && decision.plan() != null) {
                LOGGER.info("[ReForging DefaultsSync] Opening pack settings update screen (revision {}, {} new diffs / {} total)",
                        decision.plan().manifest().revision(),
                        decision.plan().newDiffsSince(decision.plan().state().reviewedRevision()),
                        decision.plan().totalApplicableChanges());
                mc.setScreen(new DefaultsSyncScreen(titleScreen, gameDir, decision.plan(), true));
            }
        } catch (Exception e) {
            LOGGER.warn("[ReForging DefaultsSync] Skipping startup sync check due to error", e);
        }
    }

    private static void onScreenInitPost(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof OptionsScreen) && !(screen instanceof KeyBindsScreen)) {
            return;
        }
        Path gameDir = FMLPaths.GAMEDIR.get();
        if (DefaultsSyncEngine.loadManifest(gameDir) == null) {
            return;
        }
        int pending = 0;
        boolean autoSync = false;
        try {
            DefaultsSyncEngine.SyncPlan quick = DefaultsSyncEngine.buildPlan(
                    gameDir, captureLiveKeybinds(), captureLiveCfgValues());
            if (quick != null) {
                pending = quick.defaultSelectedApplicableChanges();
                autoSync = quick.state().autoApplyPackDefaults();
            }
        } catch (Exception ignored) {
        }
        String label = pending > 0
                ? "Pack Settings (" + pending + ")"
                : (autoSync ? "Pack Settings (Auto)" : "Pack Settings...");
        int btnWidth = Math.max(106, Math.min(138, Minecraft.getInstance().font.width(label) + 16));
        Button button = Button.builder(Component.literal(label), b -> openManualScreen(screen))
                .bounds(screen.width - btnWidth - 8, 6, btnWidth, 20)
                .tooltip(Tooltip.create(Component.literal(pending > 0
                        ? "Open ReForging Pack Settings (" + pending + " recommended updates ready). Configure per-mod settings, Auto-Sync, or restore backups."
                        : (autoSync
                                ? "ReForging Pack Settings (Auto-Sync active). Click to customize individual mod settings or restore backups."
                                : "Open ReForging Pack Settings to configure per-mod settings, enable Auto-Sync, or restore backups."))))
                .build();
        event.addListener(button);
    }

    private static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("reforging")
                        .then(Commands.literal("defaults").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            mc.execute(() -> openManualScreen(mc.screen));
                            return 1;
                        }))
        );
        event.getDispatcher().register(
                Commands.literal("reforging-settings").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> openManualScreen(mc.screen));
                    return 1;
                })
        );
    }

    static DefaultsSyncEngine.SyncPlan buildLivePlan(Path gameDir) {
        return DefaultsSyncEngine.buildPlan(gameDir, captureLiveKeybinds(), captureLiveCfgValues());
    }

    private static void openManualScreen(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        Path gameDir = FMLPaths.GAMEDIR.get();
        DefaultsSyncEngine.SyncPlan plan = buildLivePlan(gameDir);
        if (plan == null) {
            if (mc.player != null) {
                mc.player.sendSystemMessage(
                        Component.literal("No ReForging defaults manifest found in config/.").withStyle(ChatFormatting.YELLOW));
            }
            return;
        }
        mc.setScreen(new DefaultsSyncScreen(parent, gameDir, plan, false));
    }

    /**
     * Captures the exact live keybind state from Minecraft's loaded {@link KeyMapping} array
     * so planning never drifts out of sync with in-memory bindings.
     */
    static Map<String, String> captureLiveKeybinds() {
        Map<String, String> live = new LinkedHashMap<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.options.keyMappings == null) {
            return live;
        }
        for (KeyMapping mapping : mc.options.keyMappings) {
            try {
                String keyName = mapping.getKey().getName();
                KeyModifier mod = mapping.getKeyModifier();
                String value = (mod != null && mod != KeyModifier.NONE) ? keyName + ":" + mod.name() : keyName;
                live.put(mapping.getName(), value);
            } catch (Throwable ignored) {
            }
        }
        return live;
    }

    /**
     * Captures live in-memory values for supported external mods (e.g. Xaero's Minimap) when
     * their profile files may not yet be flushed to disk.
     */
    static Map<String, Map<String, String>> captureLiveCfgValues() {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        try {
            String xaeroRadar = readLiveXaeroOption("radar_main_entity");
            if (xaeroRadar != null) {
                Map<String, String> xMap = new LinkedHashMap<>();
                xMap.put("radar_main_entity", xaeroRadar);
                out.put("config/xaero/minimap/profiles/default.cfg", xMap);
            }
        } catch (Throwable ignored) {
        }
        try {
            String emiSource = readLiveEmiIndexSource();
            if (emiSource != null) {
                Map<String, String> eMap = new LinkedHashMap<>();
                eMap.put("index-source", emiSource);
                out.put("config/emi.css", eMap);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * Immediately applies updated keybinds and reloads all affected mods in memory, verifies
     * that live {@link KeyMapping} entries match requested values, and keeps Keybind Atlas
     * synchronized so nothing reverts on shutdown or next tick.
     */
    static LiveSyncReport applyLiveChanges(Path gameDir, DefaultsSyncEngine.ApplyResult result) {
        List<String> reloaded = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int verifiedLive = 0;
        int requestedLive = 0;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return new LiveSyncReport(0, 0, reloaded, warnings);
        }

        Map<String, String> updates = result.appliedKeybinds();
        if (!updates.isEmpty()) {
            int liveUpdated = 0;
            for (KeyMapping mapping : mc.options.keyMappings) {
                String raw = updates.get(mapping.getName());
                if (raw == null) {
                    continue;
                }
                requestedLive++;
                try {
                    ParsedKey parsed = parseOptionKey(raw);
                    mapping.setKeyModifierAndCode(parsed.modifier(), parsed.key());
                    liveUpdated++;
                } catch (Exception e) {
                    warnings.add("Keybind " + mapping.getName() + ": " + e.getMessage());
                    LOGGER.warn("[ReForging DefaultsSync] Could not apply live keybind {}={}", mapping.getName(), raw, e);
                }
            }
            KeyMapping.resetMapping();
            mc.options.save();
            // Ensure disk-only additions & dead-key removals remain exact after options.save()
            try {
                DefaultsSyncEngine.patchOptionsFile(gameDir.resolve("options.txt"), updates, result.removedKeys());
            } catch (Exception e) {
                warnings.add("options.txt post-save patch warning");
                LOGGER.warn("[ReForging DefaultsSync] Post-save options.txt patch warning", e);
            }
            // Verify live memory state matches requested updates
            for (KeyMapping mapping : mc.options.keyMappings) {
                String raw = updates.get(mapping.getName());
                if (raw == null) continue;
                try {
                    ParsedKey expected = parseOptionKey(raw);
                    boolean keyMatches = expected.key().equals(mapping.getKey());
                    boolean modMatches = expected.modifier() == mapping.getKeyModifier();
                    if (keyMatches && modMatches) {
                        verifiedLive++;
                    } else {
                        warnings.add("Live verify mismatch: " + mapping.getName());
                    }
                } catch (Exception ignored) {
                }
            }
            if (liveUpdated > 0) {
                reloaded.add("Keybinds (" + verifiedLive + "/" + requestedLive + ")");
                if (syncLiveKeybindAtlas(mc.options.keyMappings, warnings)) {
                    reloaded.add("Keybind Atlas");
                }
            }
            LOGGER.info("[ReForging DefaultsSync] Applied {} live keybind updates ({} verified in memory, {} total in options.txt)",
                    liveUpdated, verifiedLive, updates.size());
        } else if (!result.removedKeys().isEmpty()) {
            try {
                DefaultsSyncEngine.patchOptionsFile(gameDir.resolve("options.txt"), Map.of(), result.removedKeys());
                reloaded.add("Obsolete keys cleaned");
            } catch (Exception ignored) {
            }
        }

        // Reload OmniWheel immediately in memory (even on TitleScreen before world ticks run)
        if (result.omniWheelUpdated()) {
            if (reloadLiveOmniWheel()) {
                reloaded.add("OmniWheel");
            } else {
                warnings.add("OmniWheel disk updated (live reload pending next tick)");
            }
        }

        // Reload Inventory Profiles Next immediately so IPN never overwrites our preset on exit
        if (result.updatedPresetTargets().contains("config/inventoryprofilesnext/inventoryprofiles.json")) {
            if (reloadLiveIpnConfig()) {
                reloaded.add("IPN Auto-Refill");
            } else {
                warnings.add("IPN disk updated (live reload skipped)");
            }
        }

        // Apply live config patches for Xaero's Minimap & PF-EMI
        for (Map.Entry<String, Map<String, String>> entry : result.appliedCfgPatches().entrySet()) {
            String rel = entry.getKey().replace('\\', '/');
            if ("config/xaero/minimap/profiles/default.cfg".equals(rel) && !entry.getValue().isEmpty()) {
                if (applyLiveXaeroMinimapPatches(entry.getValue())) {
                    reloaded.add("Xaero Minimap");
                } else {
                    warnings.add("Xaero Minimap disk updated (live reload skipped)");
                }
            } else if ("config/emi.css".equals(rel) && !entry.getValue().isEmpty()) {
                if (applyLiveEmiCssPatches(entry.getValue())) {
                    reloaded.add("EMI");
                } else {
                    warnings.add("EMI disk updated (live reload skipped)");
                }
            }
        }

        return new LiveSyncReport(verifiedLive, requestedLive, List.copyOf(reloaded), List.copyOf(warnings));
    }

    /**
     * Immediately pushes all files restored from a backup back into live in-memory mod state so
     * restoring a backup takes effect reliably without a restart or overwrite-on-exit.
     */
    static LiveSyncReport applyLiveRestore(Path gameDir, DefaultsSyncEngine.RestoreResult restore) {
        List<String> reloaded = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int verified = 0;
        int requested = 0;

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null && restore.optionsRestored()) {
            Map<String, String> diskKeys = DefaultsSyncEngine.readOptionsKeybinds(gameDir.resolve("options.txt"));
            for (KeyMapping mapping : mc.options.keyMappings) {
                String raw = diskKeys.get(mapping.getName());
                if (raw == null) continue;
                requested++;
                try {
                    ParsedKey parsed = parseOptionKey(raw);
                    mapping.setKeyModifierAndCode(parsed.modifier(), parsed.key());
                    verified++;
                } catch (Exception e) {
                    warnings.add("Restore key " + mapping.getName() + ": " + e.getMessage());
                }
            }
            KeyMapping.resetMapping();
            if (syncLiveKeybindAtlas(mc.options.keyMappings, warnings)) {
                reloaded.add("Keybind Atlas");
            }
            reloaded.add("Keybinds (" + verified + ")");
        }

        if (restore.omniWheelRestored()) {
            if (reloadLiveOmniWheel()) {
                reloaded.add("OmniWheel");
            } else {
                warnings.add("OmniWheel restored on disk (live reload skipped)");
            }
        }
        if (restore.ipnRestored()) {
            if (reloadLiveIpnConfig()) {
                reloaded.add("IPN");
            } else {
                warnings.add("IPN restored on disk (live reload skipped)");
            }
        }
        DefaultsSyncEngine.Manifest manifestForRestore = DefaultsSyncEngine.loadManifest(gameDir);
        if (restore.xaeroRestored()) {
            Path xaeroCfg = gameDir.resolve("config/xaero/minimap/profiles/default.cfg");
            Map<String, String> restoredCfg = DefaultsSyncEngine.readCfgEntries(xaeroCfg);
            Map<String, String> managedCfg = filterManagedKeys(manifestForRestore,
                    "config/xaero/minimap/profiles/default.cfg", restoredCfg);
            if (!managedCfg.isEmpty()) {
                if (applyLiveXaeroMinimapPatches(managedCfg)) {
                    reloaded.add("Xaero Minimap");
                } else {
                    warnings.add("Xaero Minimap restored on disk (live reload skipped)");
                }
            } else if (!java.nio.file.Files.exists(xaeroCfg)) {
                warnings.add("Xaero default.cfg removed (restart restores stock defaults)");
            }
        }
        if (restore.emiRestored()) {
            Path emiCss = gameDir.resolve("config/emi.css");
            Map<String, String> restoredCss = DefaultsSyncEngine.readCssEntries(emiCss);
            Map<String, String> managedCss = filterManagedKeys(manifestForRestore,
                    "config/emi.css", restoredCss);
            if (!managedCss.isEmpty()) {
                if (applyLiveEmiCssPatches(managedCss)) {
                    reloaded.add("EMI");
                } else {
                    warnings.add("EMI restored on disk (live reload skipped)");
                }
            } else if (!java.nio.file.Files.exists(emiCss)) {
                warnings.add("EMI emi.css removed (restart restores stock defaults)");
            }
        }

        return new LiveSyncReport(verified, requested, List.copyOf(reloaded), List.copyOf(warnings));
    }

    private static boolean syncLiveKeybindAtlas(KeyMapping[] mappings, List<String> warnings) {
        try {
            Class<?> setsClass = Class.forName("com.example.keybindatlas.sets.KeybindSets");
            Method saveSelected = setsClass.getMethod("saveSelected", KeyMapping[].class);
            saveSelected.invoke(null, (Object) mappings);
            LOGGER.info("[ReForging DefaultsSync] Synchronized active Keybind Atlas set");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        } catch (Throwable t) {
            LOGGER.warn("[ReForging DefaultsSync] Keybind Atlas live sync skipped: {}", t.toString());
            if (warnings != null) {
                warnings.add("Keybind Atlas live sync skipped");
            }
            return false;
        }
    }

    private static boolean reloadLiveOmniWheel() {
        try {
            Class<?> rtClass = Class.forName("de.artemis.omniwheel.client.runtime.OmniWheelClientRuntime");
            Object rt = rtClass.getMethod("getInstance").invoke(null);
            if (rt == null) return false;
            Object pm = rtClass.getMethod("profileManager").invoke(rt);
            if (pm == null) return false;
            pm.getClass().getMethod("reload").invoke(pm);
            LOGGER.info("[ReForging DefaultsSync] Reloaded OmniWheel profiles live");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        } catch (Throwable t) {
            LOGGER.warn("[ReForging DefaultsSync] Live OmniWheel reload skipped: {}", t.toString());
            return false;
        }
    }

    private static boolean reloadLiveIpnConfig() {
        try {
            Class<?> cls = Class.forName("org.anti_ad.mc.ipnext.config.ConfigScreenSettings");
            Object inst = cls.getField("INSTANCE").get(null);
            if (inst == null) return false;
            Object mgr = cls.getMethod("getSaveLoadManager").invoke(inst);
            if (mgr == null) return false;
            mgr.getClass().getMethod("load").invoke(mgr);
            LOGGER.info("[ReForging DefaultsSync] Reloaded Inventory Profiles Next config live");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        } catch (Throwable t) {
            LOGGER.warn("[ReForging DefaultsSync] Live IPN config reload skipped: {}", t.toString());
            return false;
        }
    }

    private static String readLiveEmiIndexSource() {
        try {
            Class<?> emiConfig = Class.forName("dev.emi.emi.config.EmiConfig");
            Object current = emiConfig.getField("indexSource").get(null);
            if (current == null) return null;
            Method getName = current.getClass().getMethod("getName");
            Object name = getName.invoke(current);
            return name != null ? String.valueOf(name) : String.valueOf(current);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean applyLiveEmiCssPatches(Map<String, String> patches) {
        String rawSource = patches.get("index-source");
        if (rawSource == null || rawSource.isEmpty()) {
            return false;
        }
        try {
            Class<?> emiConfig = Class.forName("dev.emi.emi.config.EmiConfig");
            Class<?> indexSourceClass = Class.forName("dev.emi.emi.config.IndexSource");
            Object matched = null;
            Object[] constants = indexSourceClass.getEnumConstants();
            if (constants != null) {
                Method getName = indexSourceClass.getMethod("getName");
                for (Object c : constants) {
                    if (rawSource.equalsIgnoreCase(String.valueOf(getName.invoke(c)))
                            || rawSource.equalsIgnoreCase(String.valueOf(c))) {
                        matched = c;
                        break;
                    }
                }
            }
            if (matched == null) {
                return false;
            }
            emiConfig.getField("indexSource").set(null, matched);
            emiConfig.getMethod("writeConfig").invoke(null);
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.level != null && mc.player != null) {
                Class<?> reloadMgr = Class.forName("dev.emi.emi.runtime.EmiReloadManager");
                reloadMgr.getMethod("reload").invoke(null);
            }
            LOGGER.info("[ReForging DefaultsSync] Applied live EMI index-source={}", rawSource);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[ReForging DefaultsSync] Live EMI sync skipped (disk config/emi.css already patched): {}",
                    t.toString());
            return false;
        }
    }

    private static String readLiveXaeroOption(String optionKey) {
        try {
            Class<?> hudModClass = Class.forName("xaero.common.HudMod");
            Object hudMod = hudModClass.getField("INSTANCE").get(null);
            if (hudMod == null) return null;
            Object channel = hudMod.getClass().getMethod("getHudConfigs").invoke(hudMod);
            if (channel == null) return null;
            Object optMgr = channel.getClass().getMethod("getConfigOptionManager").invoke(channel);
            Object ccm = channel.getClass().getMethod("getClientConfigManager").invoke(channel);
            if (optMgr == null || ccm == null) return null;
            Object profile = resolveXaeroDefaultProfile(ccm);
            if (profile == null) return null;
            Object opt = optMgr.getClass().getMethod("get", String.class).invoke(optMgr, optionKey);
            if (opt == null) return null;
            Method getMethod = findOneArgMethodFor(profile.getClass(), "get", opt.getClass());
            if (getMethod == null) return null;
            Object val = getMethod.invoke(profile, opt);
            return val != null ? String.valueOf(val) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object resolveXaeroDefaultProfile(Object ccm) throws Exception {
        Object profile = ccm.getClass().getMethod("getCurrentProfile").invoke(ccm);
        if (profile == null) return null;
        Object profileId = profile.getClass().getMethod("getId").invoke(profile);
        if (!"default".equals(profileId)) {
            Object pm = ccm.getClass().getMethod("getProfileManager").invoke(ccm);
            Object defProfile = null;
            if (pm != null) {
                try {
                    defProfile = pm.getClass().getMethod("get", String.class).invoke(pm, "default");
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (defProfile == null) return null;
            profile = defProfile;
        }
        Object resolvedId = profile.getClass().getMethod("getId").invoke(profile);
        return "default".equals(resolvedId) ? profile : null;
    }

    private static boolean applyLiveXaeroMinimapPatches(Map<String, String> patches) {
        try {
            Class<?> hudModClass = Class.forName("xaero.common.HudMod");
            Object hudMod = hudModClass.getField("INSTANCE").get(null);
            if (hudMod == null) return false;
            Object channel = hudMod.getClass().getMethod("getHudConfigs").invoke(hudMod);
            if (channel == null) return false;
            Object optMgr = channel.getClass().getMethod("getConfigOptionManager").invoke(channel);
            Object ccm = channel.getClass().getMethod("getClientConfigManager").invoke(channel);
            Object profileIO = channel.getClass().getMethod("getClientConfigProfileIO").invoke(channel);
            if (optMgr == null || ccm == null) return false;
            Object profile = resolveXaeroDefaultProfile(ccm);
            if (profile == null) return false;

            Method getOpt = optMgr.getClass().getMethod("get", String.class);
            int updated = 0;
            int verified = 0;
            for (Map.Entry<String, String> kv : patches.entrySet()) {
                Object opt = getOpt.invoke(optMgr, kv.getKey());
                if (opt == null) continue;
                Object typedVal = parseTypedValue(opt, kv.getValue());
                if (typedVal == null) continue;
                Method setMethod = findTwoArgMethodFor(profile.getClass(), "set", opt.getClass(), typedVal.getClass());
                if (setMethod == null) continue;
                setMethod.invoke(profile, opt, typedVal);
                updated++;
                Method getMethod = findOneArgMethodFor(profile.getClass(), "get", opt.getClass());
                if (getMethod != null) {
                    Object after = getMethod.invoke(profile, opt);
                    if (Objects.equals(String.valueOf(after), String.valueOf(typedVal))) {
                        verified++;
                    }
                }
            }
            if (updated > 0 && profileIO != null) {
                Method saveMethod = findOneArgMethodFor(profileIO.getClass(), "save", profile.getClass());
                if (saveMethod != null) {
                    saveMethod.invoke(profileIO, profile);
                }
                LOGGER.info("[ReForging DefaultsSync] Applied {} live Xaero Minimap config update(s) ({} verified in memory)",
                        updated, verified);
                return verified == updated;
            }
            return false;
        } catch (Throwable t) {
            LOGGER.warn("[ReForging DefaultsSync] Live Xaero Minimap sync skipped (disk file already patched): {}",
                    t.toString());
            return false;
        }
    }

    private static Map<String, String> filterManagedKeys(
            DefaultsSyncEngine.Manifest manifest,
            String targetRelPath,
            Map<String, String> diskEntries
    ) {
        if (manifest == null || diskEntries == null || diskEntries.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        String normalizedTarget = targetRelPath.replace('\\', '/');
        for (DefaultsSyncEngine.CategorySpec cat : manifest.categories()) {
            if (!normalizedTarget.equals(cat.targetRelativePath().replace('\\', '/'))) {
                continue;
            }
            for (DefaultsSyncEngine.KeybindEntry entry : cat.entries()) {
                String val = diskEntries.get(entry.key());
                if (val != null) {
                    out.put(entry.key(), val);
                }
            }
        }
        return out;
    }

    private static Object parseTypedValue(Object configOption, String raw) {
        if (configOption == null || raw == null) {
            return null;
        }
        Object sample = null;
        try {
            sample = configOption.getClass().getMethod("getDefaultValue").invoke(configOption);
        } catch (Throwable ignored) {
            return null;
        }
        String s = raw.trim();
        try {
            if (sample instanceof Integer) return Integer.valueOf(s);
            if (sample instanceof Boolean) {
                if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
                if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
                return null;
            }
            if (sample instanceof Double) return Double.valueOf(s);
            if (sample instanceof Float) return Float.valueOf(s);
            if (sample instanceof Long) return Long.valueOf(s);
            if (sample instanceof String) return s;
        } catch (NumberFormatException ignored) {
            return null;
        }
        // Never coerce non-scalar Xaero options (e.g., Set/List/Enum) to String!
        return null;
    }

    private static Method findTwoArgMethodFor(Class<?> clazz, String name, Class<?> arg0, Class<?> arg1) {
        for (Method m : clazz.getMethods()) {
            if (!name.equals(m.getName()) || m.getParameterCount() != 2) continue;
            Class<?>[] pt = m.getParameterTypes();
            if (pt[0].isAssignableFrom(arg0) && pt[1].isAssignableFrom(arg1)) {
                return m;
            }
        }
        return null;
    }

    private static Method findOneArgMethodFor(Class<?> clazz, String name, Class<?> arg0) {
        for (Method m : clazz.getMethods()) {
            if (!name.equals(m.getName()) || m.getParameterCount() != 1) continue;
            if (m.getParameterTypes()[0].isAssignableFrom(arg0)) {
                return m;
            }
        }
        return null;
    }

    private record ParsedKey(InputConstants.Key key, KeyModifier modifier) {}

    private static ParsedKey parseOptionKey(String raw) {
        int colon = raw.indexOf(':');
        String keyPart = colon >= 0 ? raw.substring(0, colon) : raw;
        String modPart = colon >= 0 ? raw.substring(colon + 1) : "";
        InputConstants.Key key = InputConstants.getKey(keyPart);
        KeyModifier modifier = modPart.isEmpty() ? KeyModifier.NONE : KeyModifier.valueFromString(modPart);
        return new ParsedKey(key, modifier);
    }
}
