package net.latrox.reforging.defaultssync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Pure-Java non-destructive Pack Settings Update engine for ReForging (Companion 1.0.24+).
 *
 * <p>Compares {@code config/reforging-defaults-manifest.json} against live in-memory client state
 * merged with local disk files ({@code options.txt}, {@code config/omniwheel/profiles.json},
 * surgical {@code .cfg}/{@code .css} files, and optional presets). Exposes structured per-entry
 * diffs distinguishing safe pack updates from protected personal customizations, supports
 * selective per-entry application (including explicit opt-in override of personal settings),
 * verifies every applied change back from disk, and provides one-click timestamped backup restore.
 */
public final class DefaultsSyncEngine {
    public static final String MANIFEST_RELATIVE_PATH = "config/reforging-defaults-manifest.json";
    public static final String STATE_RELATIVE_PATH = "config/reforging-defaults-state.json";
    public static final String BACKUPS_RELATIVE_DIR = "config/reforging-defaults-backups";
    private static final String BACKUP_META_FILE = ".reforging-backup-meta.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final DateTimeFormatter BACKUP_STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static long lastBackupEpochMs = 0L;

    private DefaultsSyncEngine() {}

    public enum EntryStatus {
        /** Matches safe pack upgrade rules (missing, old default, or managed profile update). Checked by default when category defaultSelected is true. */
        SAFE_UPDATE,
        /** Player has a personal value that differs from the pack default. Unchecked by default (protected), but can be explicitly checked to reset/override. */
        CUSTOM_DIFF,
        /** Obsolete keybind entry scheduled for removal from options.txt. */
        OBSOLETE_REMOVE,
        /** Already matches the pack default. */
        UP_TO_DATE
    }

    public enum StartupAction {
        NONE,
        AUTO_APPLIED,
        SHOW_PROMPT
    }

    public record StartupDecision(
            StartupAction action,
            SyncPlan plan,
            ApplyResult autoApplyResult
    ) {}

    public record KeybindEntry(
            String key,
            String value,
            List<String> expectedDefaults,
            List<String> onlyIfCurrentIn,
            String label,
            int addedInRevision,
            String mode,
            Boolean applyWhenMissing,
            Boolean defaultSelected,
            List<String> allowedValues
    ) {}

    public record CategorySpec(
            String id,
            String label,
            String detailTitle,
            String description,
            boolean defaultSelected,
            String kind,
            boolean applyWhenMissing,
            int addedInRevision,
            List<KeybindEntry> entries,
            List<String> removeKeys,
            String sourceRelativePath,
            String targetRelativePath,
            String managedProfileId,
            boolean activateProfile
    ) {}

    public record Manifest(
            int schemaVersion,
            int revision,
            String packVersion,
            String title,
            String summary,
            List<CategorySpec> categories
    ) {}

    public record SyncState(
            int reviewedRevision,
            String lastAction,
            String lastUpdatedUtc,
            boolean autoApplyPackDefaults
    ) {}

    public record EntryPlan(
            String id,
            String label,
            String rawKey,
            String rawCurrent,
            String rawTarget,
            String currentDisplay,
            String targetDisplay,
            EntryStatus status,
            boolean selectedByDefault,
            int addedInRevision,
            boolean optional,
            List<String> allowedValues
    ) {
        public boolean isActionable() {
            return status != EntryStatus.UP_TO_DATE;
        }

        public boolean isSafeAction() {
            return status == EntryStatus.SAFE_UPDATE || status == EntryStatus.OBSOLETE_REMOVE;
        }

        public boolean isNewSince(int reviewedRevision) {
            return addedInRevision > reviewedRevision;
        }
    }

    public record CategoryPlan(
            CategorySpec spec,
            int applicableCount,
            int preservedCustomCount,
            List<String> previewLines,
            Map<String, String> keybindChanges,
            Set<String> keysToRemove,
            boolean fileChangeNeeded,
            Map<String, String> cfgChanges,
            List<EntryPlan> entries
    ) {
        public boolean hasChanges() {
            return applicableCount > 0;
        }

        public boolean hasAnyDiffs() {
            return applicableCount > 0 || preservedCustomCount > 0;
        }

        public int totalDiffCount() {
            return applicableCount + preservedCustomCount;
        }

        public int newApplicableCount(int reviewedRevision) {
            int n = 0;
            for (EntryPlan ep : entries) {
                if (ep.isSafeAction() && ep.isNewSince(reviewedRevision)) {
                    n++;
                }
            }
            return n;
        }

        public int newCustomCount(int reviewedRevision) {
            int n = 0;
            for (EntryPlan ep : entries) {
                if (ep.status() == EntryStatus.CUSTOM_DIFF && ep.isNewSince(reviewedRevision)) {
                    n++;
                }
            }
            return n;
        }

        public int newDiffCount(int reviewedRevision) {
            return newApplicableCount(reviewedRevision) + newCustomCount(reviewedRevision);
        }
    }

    public record SyncPlan(
            Manifest manifest,
            SyncState state,
            List<CategoryPlan> categories,
            boolean freshInstallAlreadySynced
    ) {
        public int totalApplicableChanges() {
            int total = 0;
            for (CategoryPlan c : categories) {
                total += c.applicableCount();
            }
            return total;
        }

        public int totalCustomDiffs() {
            int total = 0;
            for (CategoryPlan c : categories) {
                total += c.preservedCustomCount();
            }
            return total;
        }

        public boolean hasAnyDiffs() {
            return totalApplicableChanges() > 0 || totalCustomDiffs() > 0;
        }

        public int newApplicableChangesSince(int reviewedRevision) {
            int total = 0;
            for (CategoryPlan c : categories) {
                total += c.newApplicableCount(reviewedRevision);
            }
            return total;
        }

        public int newDiffsSince(int reviewedRevision) {
            int total = 0;
            for (CategoryPlan c : categories) {
                total += c.newDiffCount(reviewedRevision);
            }
            return total;
        }

        public int defaultSelectedApplicableChanges() {
            int total = 0;
            for (CategoryPlan c : categories) {
                for (EntryPlan ep : c.entries()) {
                    if (ep.isSafeAction() && ep.selectedByDefault()) {
                        total++;
                    }
                }
            }
            return total;
        }
    }

    public record ApplyResult(
            boolean changedAnything,
            int appliedChanges,
            int preservedCustomCount,
            int customOverridesApplied,
            int verifiedOnDiskCount,
            Map<String, String> appliedKeybinds,
            Set<String> removedKeys,
            boolean omniWheelUpdated,
            Set<String> updatedPresetTargets,
            Path backupDir,
            List<String> errors,
            List<String> warnings,
            Map<String, Map<String, String>> appliedCfgPatches
    ) {}

    public record BackupInfo(
            String name,
            Path directory,
            List<String> relativeFiles
    ) {
        public boolean isPreRestore() {
            return name != null && (name.startsWith("pre-restore-") || name.endsWith("-pre-restore") || name.contains("-pre-restore-"));
        }
    }

    public record RestoreResult(
            boolean restoredAnything,
            Path sourceBackupDir,
            Path safetyBackupDir,
            List<String> restoredFiles,
            boolean optionsRestored,
            boolean omniWheelRestored,
            boolean ipnRestored,
            boolean xaeroRestored,
            boolean emiRestored,
            List<String> errors
    ) {}

    public static Manifest loadManifest(Path gameDir) {
        Path manifestPath = gameDir.resolve(MANIFEST_RELATIVE_PATH);
        if (!Files.isRegularFile(manifestPath)) {
            return null;
        }
        try {
            String raw = Files.readString(manifestPath, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            int schemaVersion = getInt(root, "schemaVersion", 1);
            int revision = getInt(root, "revision", 0);
            if (revision <= 0) {
                return null;
            }
            String packVersion = getString(root, "packVersion", "");
            String title = getString(root, "title", "ReForging Pack Settings");
            String summary = getString(root, "summary", "");
            List<CategorySpec> categories = new ArrayList<>();
            JsonArray arr = root.has("categories") && root.get("categories").isJsonArray()
                    ? root.getAsJsonArray("categories") : new JsonArray();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject c = el.getAsJsonObject();
                String id = getString(c, "id", "");
                String kind = getString(c, "kind", "");
                if (id.isEmpty() || kind.isEmpty()) continue;
                String catLabel = getString(c, "label", id);
                String catDetailTitle = getString(c, "detailTitle", catLabel);
                int catAddedInRev = getInt(c, "addedInRevision", 1);
                List<KeybindEntry> entries = new ArrayList<>();
                if (c.has("entries") && c.get("entries").isJsonArray()) {
                    for (JsonElement ee : c.getAsJsonArray("entries")) {
                        if (!ee.isJsonObject()) continue;
                        JsonObject eo = ee.getAsJsonObject();
                        String key = getString(eo, "key", "");
                        String value = getString(eo, "value", "");
                        if (key.isEmpty() || value.isEmpty()) continue;
                        Boolean entryApplyWhenMissing = eo.has("applyWhenMissing") && eo.get("applyWhenMissing").isJsonPrimitive()
                                ? eo.get("applyWhenMissing").getAsBoolean() : null;
                        Boolean entryDefaultSelected = eo.has("defaultSelected") && eo.get("defaultSelected").isJsonPrimitive()
                                ? eo.get("defaultSelected").getAsBoolean() : null;
                        entries.add(new KeybindEntry(
                                key,
                                value,
                                getStringList(eo, "expectedDefaults"),
                                getStringList(eo, "onlyIfCurrentIn"),
                                getString(eo, "label", key),
                                getInt(eo, "addedInRevision", catAddedInRev),
                                getString(eo, "mode", ""),
                                entryApplyWhenMissing,
                                entryDefaultSelected,
                                List.copyOf(getStringList(eo, "allowedValues"))
                        ));
                    }
                }
                categories.add(new CategorySpec(
                        id,
                        catLabel,
                        catDetailTitle,
                        getString(c, "description", ""),
                        getBoolean(c, "defaultSelected", true),
                        kind,
                        getBoolean(c, "applyWhenMissing", false),
                        catAddedInRev,
                        List.copyOf(entries),
                        List.copyOf(getStringList(c, "removeKeys")),
                        getString(c, "sourceRelativePath", ""),
                        getString(c, "targetRelativePath", ""),
                        getString(c, "managedProfileId", ""),
                        getBoolean(c, "activateProfile", false)
                ));
            }
            return new Manifest(schemaVersion, revision, packVersion, title, summary, List.copyOf(categories));
        } catch (Exception e) {
            return null;
        }
    }

    public static SyncState loadState(Path gameDir) {
        Path statePath = gameDir.resolve(STATE_RELATIVE_PATH);
        if (!Files.isRegularFile(statePath)) {
            return new SyncState(0, "none", "", false);
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(statePath, StandardCharsets.UTF_8)).getAsJsonObject();
            return new SyncState(
                    getInt(root, "reviewedRevision", 0),
                    getString(root, "lastAction", "none"),
                    getString(root, "lastUpdatedUtc", ""),
                    getBoolean(root, "autoApplyPackDefaults", false)
            );
        } catch (Exception e) {
            return new SyncState(0, "corrupt_reset", "", false);
        }
    }

    public static void saveState(Path gameDir, int reviewedRevision, String action) throws IOException {
        saveState(gameDir, reviewedRevision, action, loadState(gameDir).autoApplyPackDefaults());
    }

    public static void saveState(
            Path gameDir,
            int reviewedRevision,
            String action,
            boolean autoApplyPackDefaults
    ) throws IOException {
        Path statePath = gameDir.resolve(STATE_RELATIVE_PATH);
        Files.createDirectories(statePath.getParent());
        JsonObject obj = new JsonObject();
        obj.addProperty("reviewedRevision", reviewedRevision);
        obj.addProperty("lastAction", action);
        obj.addProperty("autoApplyPackDefaults", autoApplyPackDefaults);
        obj.addProperty("lastUpdatedUtc", Instant.now().toString());
        atomicWrite(statePath, GSON.toJson(obj) + "\n");
    }

    /**
     * Evaluates all categories against local disk files (offline / CLI / test compatibility overload).
     */
    public static SyncPlan buildPlan(Path gameDir) {
        return buildPlan(gameDir, Map.of(), Map.of());
    }

    /**
     * Evaluates all categories against live client state merged over local disk files so
     * newly registered mod keybinds and in-memory config changes are always reflected accurately.
     */
    public static SyncPlan buildPlan(
            Path gameDir,
            Map<String, String> liveKeybinds,
            Map<String, Map<String, String>> liveCfgOverrides
    ) {
        Manifest manifest = loadManifest(gameDir);
        if (manifest == null) {
            return null;
        }
        SyncState state = loadState(gameDir);
        Map<String, String> effectiveOptions = new LinkedHashMap<>(readOptionsKeybinds(gameDir.resolve("options.txt")));
        if (liveKeybinds != null && !liveKeybinds.isEmpty()) {
            effectiveOptions.putAll(liveKeybinds);
        }

        boolean hasLiveKeys = liveKeybinds != null && !liveKeybinds.isEmpty();
        List<CategoryPlan> plans = new ArrayList<>();
        for (CategorySpec cat : manifest.categories()) {
            Map<String, String> catLiveCfg = liveCfgOverrides != null
                    ? liveCfgOverrides.getOrDefault(cat.targetRelativePath().replace('\\', '/'), Map.of())
                    : Map.of();
            plans.add(planCategory(gameDir, cat, effectiveOptions, hasLiveKeys, liveKeybinds != null ? liveKeybinds : Map.of(), catLiveCfg));
        }

        boolean noStateYet = !Files.isRegularFile(gameDir.resolve(STATE_RELATIVE_PATH));
        int defaultChanges = 0;
        for (CategoryPlan p : plans) {
            for (EntryPlan ep : p.entries()) {
                if (ep.isSafeAction() && ep.selectedByDefault()) {
                    defaultChanges++;
                }
            }
        }
        boolean freshAlreadySynced = noStateYet && defaultChanges == 0;
        return new SyncPlan(manifest, state, List.copyOf(plans), freshAlreadySynced);
    }

    public static SyncPlan checkStartupPrompt(Path gameDir) {
        return checkStartupPrompt(gameDir, Map.of(), Map.of());
    }

    /**
     * Evaluates startup sync behavior strictly at most once per manifest revision:
     * <ul>
     *   <li>If {@code reviewedRevision >= manifest.revision}: does nothing ({@link StartupAction#NONE}).</li>
     *   <li>If {@code autoApplyPackDefaults} is enabled: automatically backs up and applies ALL pack defaults
     *       silently without nagging ({@link StartupAction#AUTO_APPLIED}), or quietly bumps revision if already synced.</li>
     *   <li>Otherwise: silently bumps revision on fresh installs or revisions with zero new diffs; shows the
     *       update prompt ONCE if this revision introduced new changes ({@link StartupAction#SHOW_PROMPT}).</li>
     * </ul>
     */
    public static StartupDecision evaluateStartup(
            Path gameDir,
            Map<String, String> liveKeybinds,
            Map<String, Map<String, String>> liveCfgOverrides
    ) {
        return evaluateStartup(gameDir, liveKeybinds, liveCfgOverrides, false);
    }

    /**
     * Evaluates startup sync behavior. When {@code deferStatePersistence} is {@code true} (used by the
     * live client), advancing {@code reviewedRevision} after an auto-apply is deferred until live
     * in-memory reloads are also verified. State write failures on fresh/up-to-date bumps are surfaced
     * via {@link StartupAction#AUTO_APPLIED} with an error result instead of being silently swallowed.
     */
    public static StartupDecision evaluateStartup(
            Path gameDir,
            Map<String, String> liveKeybinds,
            Map<String, Map<String, String>> liveCfgOverrides,
            boolean deferStatePersistence
    ) {
        SyncPlan plan = buildPlan(gameDir, liveKeybinds, liveCfgOverrides);
        if (plan == null) {
            return new StartupDecision(StartupAction.NONE, null, null);
        }
        if (plan.state().reviewedRevision() >= plan.manifest().revision()) {
            return new StartupDecision(StartupAction.NONE, plan, null);
        }
        if (plan.state().autoApplyPackDefaults()) {
            if (plan.hasAnyDiffs()) {
                ApplyResult applied = applyAllPackDefaults(gameDir, plan, !deferStatePersistence);
                return new StartupDecision(StartupAction.AUTO_APPLIED, plan, applied);
            }
            try {
                saveState(gameDir, plan.manifest().revision(), "auto_synced_up_to_date", true);
            } catch (IOException e) {
                return new StartupDecision(StartupAction.AUTO_APPLIED, plan,
                        emptyErrorResult("Could not save sync state: " + e.getMessage()));
            }
            return new StartupDecision(StartupAction.NONE, plan, null);
        }
        if (plan.freshInstallAlreadySynced() || plan.newDiffsSince(plan.state().reviewedRevision()) == 0) {
            try {
                saveState(gameDir, plan.manifest().revision(), "auto_synced_fresh", false);
            } catch (IOException e) {
                return new StartupDecision(StartupAction.AUTO_APPLIED, plan,
                        emptyErrorResult("Could not save initial sync state: " + e.getMessage()));
            }
            return new StartupDecision(StartupAction.NONE, plan, null);
        }
        return new StartupDecision(StartupAction.SHOW_PROMPT, plan, null);
    }

    /**
     * Checks whether the Pack Settings Update prompt should appear on TitleScreen startup.
     */
    public static SyncPlan checkStartupPrompt(
            Path gameDir,
            Map<String, String> liveKeybinds,
            Map<String, Map<String, String>> liveCfgOverrides
    ) {
        StartupDecision decision = evaluateStartup(gameDir, liveKeybinds, liveCfgOverrides);
        return decision.action() == StartupAction.SHOW_PROMPT ? decision.plan() : null;
    }

    /**
     * Applies EVERY actionable pack default across ALL categories (including resetting diverged
     * personal binds/configs to the canonical pack standard, with a timestamped backup saved first)
     * and enables {@code autoApplyPackDefaults} for future pack updates.
     */
    public static ApplyResult applyAllPackDefaults(Path gameDir, SyncPlan plan) {
        return applyAllPackDefaults(gameDir, plan, true);
    }

    public static ApplyResult applyAllPackDefaults(Path gameDir, SyncPlan plan, boolean persistStateOnSuccess) {
        if (plan == null) {
            return emptyErrorResult("No manifest loaded");
        }
        Map<String, Set<String>> allIds = new LinkedHashMap<>();
        for (CategoryPlan cp : plan.categories()) {
            Set<String> ids = new LinkedHashSet<>();
            for (EntryPlan ep : cp.entries()) {
                if (ep.isActionable()) {
                    ids.add(ep.id());
                }
            }
            if (!ids.isEmpty()) {
                allIds.put(cp.spec().id(), ids);
            }
        }
        return applySelectedEntries(gameDir, plan, allIds, Map.of(), Boolean.TRUE, persistStateOnSuccess);
    }

    /**
     * Applies all safe updates inside the selected categories (legacy whole-category API).
     */
    public static ApplyResult applySelected(Path gameDir, SyncPlan plan, Set<String> selectedCategoryIds) {
        if (plan == null) {
            return emptyErrorResult("No manifest loaded");
        }
        Map<String, Set<String>> byCategory = new LinkedHashMap<>();
        for (CategoryPlan cp : plan.categories()) {
            if (!selectedCategoryIds.contains(cp.spec().id())) {
                continue;
            }
            Set<String> ids = new LinkedHashSet<>();
            for (EntryPlan ep : cp.entries()) {
                if (ep.isSafeAction()) {
                    ids.add(ep.id());
                }
            }
            if (!ids.isEmpty()) {
                byCategory.put(cp.spec().id(), ids);
            }
        }
        return applySelectedEntries(gameDir, plan, byCategory, Map.of(), null, true);
    }

    public static ApplyResult applySelectedEntries(
            Path gameDir,
            SyncPlan plan,
            Map<String, Set<String>> selectedEntryIdsByCategory
    ) {
        return applySelectedEntries(gameDir, plan, selectedEntryIdsByCategory, Map.of(), null, true);
    }

    public static ApplyResult applySelectedEntries(
            Path gameDir,
            SyncPlan plan,
            Map<String, Set<String>> selectedEntryIdsByCategory,
            Map<String, Map<String, String>> customTargetValuesByCategory,
            Boolean setAutoApplyPackDefaults
    ) {
        return applySelectedEntries(gameDir, plan, selectedEntryIdsByCategory, customTargetValuesByCategory,
                setAutoApplyPackDefaults, true);
    }

    /**
     * Applies the exact entry IDs selected per category (including any {@link EntryStatus#CUSTOM_DIFF}
     * entries or explicit in-game value overrides), creating a complete staged timestamped backup first
     * and verifying every written file back from disk.
     */
    public static ApplyResult applySelectedEntries(
            Path gameDir,
            SyncPlan plan,
            Map<String, Set<String>> selectedEntryIdsByCategory,
            Map<String, Map<String, String>> customTargetValuesByCategory,
            Boolean setAutoApplyPackDefaults,
            boolean persistStateOnSuccess
    ) {
        if (plan == null) {
            return emptyErrorResult("No manifest loaded");
        }
        Map<String, String> mergedKeybinds = new LinkedHashMap<>();
        Set<String> mergedRemovals = new LinkedHashSet<>();
        List<CategoryPlan> selectedOmniWheel = new ArrayList<>();
        List<CategoryPlan> selectedFilePresets = new ArrayList<>();
        Map<CategoryPlan, Map<String, String>> selectedCfgMerges = new LinkedHashMap<>();
        Map<CategoryPlan, Map<String, String>> selectedCssMerges = new LinkedHashMap<>();

        int preservedCustom = 0;
        int customOverrides = 0;

        for (CategoryPlan cp : plan.categories()) {
            Set<String> chosenIds = selectedEntryIdsByCategory.getOrDefault(cp.spec().id(), Set.of());
            Map<String, String> valueOverrides = customTargetValuesByCategory != null
                    ? customTargetValuesByCategory.getOrDefault(cp.spec().id(), Map.of())
                    : Map.of();
            for (EntryPlan ep : cp.entries()) {
                if (ep.status() == EntryStatus.CUSTOM_DIFF && !chosenIds.contains(ep.id())) {
                    preservedCustom++;
                }
            }
            if (chosenIds.isEmpty()) {
                continue;
            }
            for (EntryPlan ep : cp.entries()) {
                if (!chosenIds.contains(ep.id())) {
                    continue;
                }
                String effectiveTarget = valueOverrides.getOrDefault(ep.id(), ep.rawTarget());
                boolean hasExplicitValueOverride = valueOverrides.containsKey(ep.id())
                        && !Objects.equals(effectiveTarget, ep.rawCurrent());
                if (!ep.isActionable() && !hasExplicitValueOverride) {
                    continue;
                }
                if (ep.status() == EntryStatus.CUSTOM_DIFF) {
                    customOverrides++;
                }
                switch (cp.spec().kind()) {
                    case "keybind_add", "keybind_remap", "keybind_sync" -> {
                        if (ep.status() == EntryStatus.OBSOLETE_REMOVE) {
                            mergedRemovals.add(ep.rawKey());
                        } else {
                            mergedKeybinds.put(ep.rawKey(), effectiveTarget);
                            mergedRemovals.remove(ep.rawKey());
                        }
                    }
                    case "omniwheel_merge" -> {
                        if (!selectedOmniWheel.contains(cp)) {
                            selectedOmniWheel.add(cp);
                        }
                    }
                    case "file_preset" -> {
                        if (!selectedFilePresets.contains(cp)) {
                            selectedFilePresets.add(cp);
                        }
                    }
                    case "cfg_merge" -> selectedCfgMerges
                            .computeIfAbsent(cp, k -> new LinkedHashMap<>())
                            .put(ep.rawKey(), effectiveTarget);
                    case "css_merge" -> selectedCssMerges
                            .computeIfAbsent(cp, k -> new LinkedHashMap<>())
                            .put(ep.rawKey(), effectiveTarget);
                    default -> {
                        // ignore unknown future kinds safely
                    }
                }
            }
        }

        boolean needsAnyWrite = !mergedKeybinds.isEmpty()
                || !mergedRemovals.isEmpty()
                || !selectedOmniWheel.isEmpty()
                || !selectedFilePresets.isEmpty()
                || !selectedCfgMerges.isEmpty()
                || !selectedCssMerges.isEmpty();
        if (!needsAnyWrite) {
            try {
                boolean persistAuto = setAutoApplyPackDefaults != null
                        ? setAutoApplyPackDefaults
                        : plan.state().autoApplyPackDefaults();
                saveState(gameDir, plan.manifest().revision(), "applied_noop", persistAuto);
            } catch (IOException e) {
                return new ApplyResult(false, 0, preservedCustom, 0, 0,
                        Map.of(), Set.of(), false, Set.of(), null,
                        List.of("state: " + e.getMessage()), List.of(), Map.of());
            }
            return new ApplyResult(false, 0, preservedCustom, 0, 0,
                    Map.of(), Set.of(), false, Set.of(), null, List.of(), List.of(), Map.of());
        }

        // Phase 0: Complete pre-flight backup BEFORE mutating any setting file.
        // If backup fails for any target, abort immediately without modifying disk or live state.
        Set<String> plannedTargets = new LinkedHashSet<>();
        if (!mergedKeybinds.isEmpty() || !mergedRemovals.isEmpty()) {
            plannedTargets.add("options.txt");
        }
        for (CategoryPlan cp : selectedOmniWheel) {
            if (!cp.spec().targetRelativePath().isEmpty()) {
                plannedTargets.add(cp.spec().targetRelativePath().replace('\\', '/'));
            }
        }
        for (CategoryPlan cp : selectedFilePresets) {
            if (!cp.spec().targetRelativePath().isEmpty()) {
                plannedTargets.add(cp.spec().targetRelativePath().replace('\\', '/'));
            }
        }
        for (CategoryPlan cp : selectedCfgMerges.keySet()) {
            if (!cp.spec().targetRelativePath().isEmpty()) {
                plannedTargets.add(cp.spec().targetRelativePath().replace('\\', '/'));
            }
        }
        for (CategoryPlan cp : selectedCssMerges.keySet()) {
            if (!cp.spec().targetRelativePath().isEmpty()) {
                plannedTargets.add(cp.spec().targetRelativePath().replace('\\', '/'));
            }
        }

        Path backupDir = createBackupDir(gameDir, "");
        Path stagingBackupDir = backupDir.resolveSibling(".staging-" + backupDir.getFileName().toString());
        long backupEpochMs = nextBackupEpochMs();
        List<String> backedUpFiles = new ArrayList<>();
        List<String> originallyMissingFiles = new ArrayList<>();
        try {
            Files.createDirectories(stagingBackupDir);
            for (String relTarget : plannedTargets) {
                Path dst = safeResolve(gameDir, relTarget);
                if (Files.isRegularFile(dst)) {
                    backupIfExists(gameDir, dst, stagingBackupDir);
                    backedUpFiles.add(relTarget);
                } else {
                    originallyMissingFiles.add(relTarget);
                }
            }
            // Persist originallyMissing BEFORE any mutation & atomically publish the backup dir
            writeBackupMeta(stagingBackupDir, backupEpochMs, "apply", "complete",
                    backedUpFiles, originallyMissingFiles, Map.of());
            moveDirectoryAtomically(stagingBackupDir, backupDir);
        } catch (Exception backupEx) {
            deleteDirectoryQuietly(stagingBackupDir);
            return new ApplyResult(
                    false, 0, preservedCustom, 0, 0,
                    Map.of(), Set.of(), false, Set.of(), null,
                    List.of("Backup failed (no settings were changed): " + backupEx.getMessage()),
                    List.of(), Map.of());
        }

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int appliedCount = 0;
        int verifiedCount = 0;
        boolean omniWheelUpdated = false;
        Set<String> updatedPresetTargets = new LinkedHashSet<>();
        Map<String, String> verifiedKeybinds = new LinkedHashMap<>();
        Set<String> verifiedRemovals = new LinkedHashSet<>();
        Map<String, Map<String, String>> verifiedCfgPatches = new LinkedHashMap<>();

        // 1. Update options.txt
        if (!mergedKeybinds.isEmpty() || !mergedRemovals.isEmpty()) {
            try {
                Path optionsPath = gameDir.resolve("options.txt");
                int diskPatched = patchOptionsFile(optionsPath, mergedKeybinds, mergedRemovals);
                Map<String, String> diskAfter = readOptionsKeybinds(optionsPath);
                int liveVerifiedForOptions = 0;
                for (Map.Entry<String, String> kv : mergedKeybinds.entrySet()) {
                    if (Objects.equals(diskAfter.get(kv.getKey()), kv.getValue())) {
                        verifiedCount++;
                        verifiedKeybinds.put(kv.getKey(), kv.getValue());
                        liveVerifiedForOptions++;
                    } else {
                        warnings.add("Keybind verify mismatch: " + kv.getKey());
                    }
                }
                for (String rem : mergedRemovals) {
                    if (!diskAfter.containsKey(rem)) {
                        verifiedCount++;
                        verifiedRemovals.add(rem);
                        liveVerifiedForOptions++;
                    } else {
                        warnings.add("Keybind removal verify mismatch: " + rem);
                    }
                }
                appliedCount += Math.max(diskPatched, liveVerifiedForOptions);
            } catch (Exception e) {
                errors.add("options.txt: " + e.getMessage());
            }
        }

        // 2. Smart-merge OmniWheel profiles.json
        for (CategoryPlan cp : selectedOmniWheel) {
            try {
                Path src = safeResolve(gameDir, cp.spec().sourceRelativePath());
                Path dst = safeResolve(gameDir, cp.spec().targetRelativePath());
                if (mergeOmniWheelProfiles(src, dst, cp.spec().managedProfileId(), cp.spec().activateProfile())) {
                    if (!isOmniWheelMergeNeeded(src, dst, cp.spec().managedProfileId())) {
                        omniWheelUpdated = true;
                        appliedCount++;
                        verifiedCount++;
                    } else {
                        warnings.add("OmniWheel profile verify mismatch");
                    }
                }
            } catch (Exception e) {
                errors.add(cp.spec().id() + ": " + e.getMessage());
            }
        }

        // 3. File presets (e.g. IPN Auto-Refill)
        for (CategoryPlan cp : selectedFilePresets) {
            try {
                Path src = safeResolve(gameDir, cp.spec().sourceRelativePath());
                Path dst = safeResolve(gameDir, cp.spec().targetRelativePath());
                if (Files.isRegularFile(src)) {
                    copyFileAtomically(src, dst);
                    if (Files.isRegularFile(dst) && filesMatchPreset(src, dst)) {
                        appliedCount++;
                        verifiedCount++;
                        updatedPresetTargets.add(cp.spec().targetRelativePath().replace('\\', '/'));
                    } else {
                        warnings.add("Preset verify mismatch: " + cp.spec().targetRelativePath());
                    }
                }
            } catch (Exception e) {
                errors.add(cp.spec().id() + ": " + e.getMessage());
            }
        }

        // 4. Surgical key = value .cfg patches (also creates minimal file when applyWhenMissing=true)
        for (Map.Entry<CategoryPlan, Map<String, String>> entry : selectedCfgMerges.entrySet()) {
            CategoryPlan cp = entry.getKey();
            Map<String, String> patches = entry.getValue();
            if (patches.isEmpty()) continue;
            try {
                Path dst = safeResolve(gameDir, cp.spec().targetRelativePath());
                String relTarget = cp.spec().targetRelativePath().replace('\\', '/');
                int diskPatched = 0;
                if (!Files.isRegularFile(dst) && cp.spec().applyWhenMissing()) {
                    StringBuilder sb = new StringBuilder();
                    for (Map.Entry<String, String> kv : patches.entrySet()) {
                        sb.append(kv.getKey()).append(" = ").append(kv.getValue()).append('\n');
                    }
                    atomicWrite(dst, sb.toString());
                    diskPatched = patches.size();
                } else if (Files.isRegularFile(dst)) {
                    diskPatched = patchCfgFile(dst, patches);
                }
                Map<String, String> diskAfter = readCfgEntries(dst);
                Map<String, String> verifiedForFile = new LinkedHashMap<>();
                for (Map.Entry<String, String> kv : patches.entrySet()) {
                    if (Objects.equals(diskAfter.get(kv.getKey()), kv.getValue())) {
                        verifiedCount++;
                        verifiedForFile.put(kv.getKey(), kv.getValue());
                    } else {
                        warnings.add("CFG verify mismatch: " + kv.getKey());
                    }
                }
                if (!verifiedForFile.isEmpty()) {
                    verifiedCfgPatches.computeIfAbsent(relTarget, k -> new LinkedHashMap<>()).putAll(verifiedForFile);
                    appliedCount += Math.max(diskPatched, verifiedForFile.size());
                }
            } catch (Exception e) {
                errors.add(cp.spec().id() + ": " + e.getMessage());
            }
        }

        // 5. Surgical key: value; .css patches (e.g. config/emi.css)
        for (Map.Entry<CategoryPlan, Map<String, String>> entry : selectedCssMerges.entrySet()) {
            CategoryPlan cp = entry.getKey();
            Map<String, String> patches = entry.getValue();
            if (patches.isEmpty()) continue;
            try {
                Path dst = safeResolve(gameDir, cp.spec().targetRelativePath());
                String relTarget = cp.spec().targetRelativePath().replace('\\', '/');
                int diskPatched = 0;
                if (!Files.isRegularFile(dst) && cp.spec().applyWhenMissing()) {
                    Path src = cp.spec().sourceRelativePath().isEmpty()
                            ? null
                            : safeResolve(gameDir, cp.spec().sourceRelativePath());
                    if (src != null && Files.isRegularFile(src)) {
                        copyFileAtomically(src, dst);
                        // Also patch requested custom/target overrides onto the freshly copied preset!
                        patchCssFile(dst, patches);
                    } else {
                        StringBuilder sb = new StringBuilder("#general {\n");
                        for (Map.Entry<String, String> kv : patches.entrySet()) {
                            sb.append('\t').append(kv.getKey()).append(": ").append(kv.getValue()).append(";\n");
                        }
                        sb.append("}\n");
                        atomicWrite(dst, sb.toString());
                    }
                    diskPatched = patches.size();
                } else if (Files.isRegularFile(dst)) {
                    diskPatched = patchCssFile(dst, patches);
                }
                Map<String, String> diskAfter = readCssEntries(dst);
                Map<String, String> verifiedForFile = new LinkedHashMap<>();
                for (Map.Entry<String, String> kv : patches.entrySet()) {
                    if (Objects.equals(diskAfter.get(kv.getKey()), kv.getValue())) {
                        verifiedCount++;
                        verifiedForFile.put(kv.getKey(), kv.getValue());
                    } else {
                        warnings.add("CSS verify mismatch: " + kv.getKey());
                    }
                }
                if (!verifiedForFile.isEmpty()) {
                    verifiedCfgPatches.computeIfAbsent(relTarget, k -> new LinkedHashMap<>()).putAll(verifiedForFile);
                    appliedCount += Math.max(diskPatched, verifiedForFile.size());
                }
            } catch (Exception e) {
                errors.add(cp.spec().id() + ": " + e.getMessage());
            }
        }

        // Record exact post-apply SHA-256 of any newly created files so Restore ONLY deletes unmodified files
        // and preserves any file the player later customized!
        Map<String, String> createdFileHashes = new LinkedHashMap<>();
        for (String relMissing : originallyMissingFiles) {
            try {
                Path dst = safeResolve(gameDir, relMissing);
                if (Files.isRegularFile(dst)) {
                    createdFileHashes.put(relMissing, sha256(dst));
                }
            } catch (IOException ignored) {
            }
        }
        try {
            writeBackupMeta(backupDir, backupEpochMs, "apply", "complete",
                    backedUpFiles, originallyMissingFiles, createdFileHashes);
        } catch (IOException e) {
            warnings.add("Backup metadata update warning: " + e.getMessage());
        }

        if (persistStateOnSuccess && errors.isEmpty() && warnings.isEmpty()) {
            try {
                boolean persistAuto = setAutoApplyPackDefaults != null
                        ? setAutoApplyPackDefaults
                        : plan.state().autoApplyPackDefaults();
                String actionTag = persistAuto
                        ? "auto_applied_pack_defaults"
                        : (customOverrides > 0 ? "applied_with_overrides" : "applied");
                saveState(gameDir, plan.manifest().revision(), actionTag, persistAuto);
            } catch (IOException e) {
                errors.add("state: " + e.getMessage());
            }
        }

        Map<String, Map<String, String>> frozenCfgPatches = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> e : verifiedCfgPatches.entrySet()) {
            frozenCfgPatches.put(e.getKey(), Collections.unmodifiableMap(e.getValue()));
        }

        return new ApplyResult(
                appliedCount > 0,
                appliedCount,
                preservedCustom,
                customOverrides,
                verifiedCount,
                Collections.unmodifiableMap(verifiedKeybinds),
                Collections.unmodifiableSet(verifiedRemovals),
                omniWheelUpdated,
                Collections.unmodifiableSet(updatedPresetTargets),
                backupDir,
                List.copyOf(errors),
                List.copyOf(warnings),
                Collections.unmodifiableMap(frozenCfgPatches)
        );
    }

    /**
     * Lists available complete timestamped backups under {@code config/reforging-defaults-backups/} strictly
     * newest-first by creation timestamp (skipping hidden staging directories and incomplete backups).
     */
    public static List<BackupInfo> listBackups(Path gameDir) {
        Path base = gameDir.resolve(BACKUPS_RELATIVE_DIR);
        if (!Files.isDirectory(base)) {
            return List.of();
        }
        record RankedBackup(long epochMs, BackupInfo info) {}
        List<RankedBackup> ranked = new ArrayList<>();
        try (Stream<Path> children = Files.list(base)) {
            List<Path> dirs = children
                    .filter(Files::isDirectory)
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .toList();
            for (Path dir : dirs) {
                BackupMeta meta = readBackupMeta(dir);
                if (meta != null && !"complete".equals(meta.status())) {
                    continue;
                }
                Set<String> files = new LinkedHashSet<>();
                try (Stream<Path> walk = Files.walk(dir)) {
                    walk.filter(Files::isRegularFile)
                            .map(f -> dir.relativize(f).toString().replace('\\', '/'))
                            .filter(rel -> !BACKUP_META_FILE.equals(rel))
                            .sorted()
                            .forEach(files::add);
                } catch (IOException ignored) {
                }
                if (meta != null) {
                    files.addAll(meta.createdFileHashes().keySet());
                    files.addAll(meta.originallyMissing());
                }
                if (!files.isEmpty()) {
                    long epochMs = meta != null && meta.createdAtEpochMs() > 0L
                            ? meta.createdAtEpochMs()
                            : readDirMtimeMs(dir);
                    List<String> sortedFiles = new ArrayList<>(files);
                    Collections.sort(sortedFiles);
                    ranked.add(new RankedBackup(epochMs, new BackupInfo(dir.getFileName().toString(), dir, List.copyOf(sortedFiles))));
                }
            }
        } catch (IOException ignored) {
        }
        ranked.sort(Comparator.comparingLong(RankedBackup::epochMs).reversed()
                .thenComparing((RankedBackup r) -> r.info().name(), Comparator.reverseOrder()));
        List<BackupInfo> out = new ArrayList<>(ranked.size());
        for (RankedBackup r : ranked) {
            out.add(r.info());
        }
        return List.copyOf(out);
    }

    /**
     * Restores all files from a timestamped backup directory back into {@code gameDir} and safely removes
     * ONLY unmodified newly-created files (preserving any newly-created file the player edited since apply
     * and reporting an explicit conflict error). Creates a staged timestamp-ordered safety snapshot first.
     */
    public static RestoreResult restoreBackup(Path gameDir, Path backupDir) {
        if (backupDir == null || !Files.isDirectory(backupDir)) {
            return new RestoreResult(false, backupDir, null, List.of(), false, false, false, false, false,
                    List.of("Backup directory not found"));
        }
        Path normalizedBase = gameDir.resolve(BACKUPS_RELATIVE_DIR).toAbsolutePath().normalize();
        Path normalizedBackup = backupDir.toAbsolutePath().normalize();
        if (!normalizedBackup.startsWith(normalizedBase)) {
            return new RestoreResult(false, backupDir, null, List.of(), false, false, false, false, false,
                    List.of("Backup directory outside allowed backups folder"));
        }

        List<String> relFiles = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(normalizedBackup)) {
            walk.filter(Files::isRegularFile)
                    .map(f -> normalizedBackup.relativize(f).toString().replace('\\', '/'))
                    .filter(rel -> !BACKUP_META_FILE.equals(rel))
                    .sorted()
                    .forEach(relFiles::add);
        } catch (IOException e) {
            return new RestoreResult(false, backupDir, null, List.of(), false, false, false, false, false,
                    List.of("Could not scan backup: " + e.getMessage()));
        }
        BackupMeta sourceMeta = readBackupMeta(normalizedBackup);
        Set<String> candidateDeletes = new LinkedHashSet<>();
        if (sourceMeta != null) {
            candidateDeletes.addAll(sourceMeta.createdFileHashes().keySet());
            candidateDeletes.addAll(sourceMeta.originallyMissing());
        }
        candidateDeletes.removeAll(relFiles);
        if (relFiles.isEmpty() && candidateDeletes.isEmpty()) {
            return new RestoreResult(false, backupDir, null, List.of(), false, false, false, false, false,
                    List.of("Backup contains no restorable entries"));
        }

        // Pre-flight staged safety snapshot BEFORE mutating any file on disk
        Path safetyDir = createBackupDir(gameDir, "pre-restore");
        Path stagingSafetyDir = safetyDir.resolveSibling(".staging-" + safetyDir.getFileName().toString());
        long safetyEpochMs = nextBackupEpochMs();
        List<String> safetyBackedUp = new ArrayList<>();
        List<String> safetyOriginallyMissing = new ArrayList<>();
        Set<String> allRestoreTargets = new LinkedHashSet<>(relFiles);
        allRestoreTargets.addAll(candidateDeletes);
        try {
            Files.createDirectories(stagingSafetyDir);
            for (String rel : allRestoreTargets) {
                Path dst = safeResolve(gameDir, rel);
                if (Files.isRegularFile(dst)) {
                    backupIfExists(gameDir, dst, stagingSafetyDir);
                    safetyBackedUp.add(rel);
                } else {
                    safetyOriginallyMissing.add(rel);
                }
            }
            writeBackupMeta(stagingSafetyDir, safetyEpochMs, "pre_restore", "complete",
                    safetyBackedUp, safetyOriginallyMissing, Map.of());
            moveDirectoryAtomically(stagingSafetyDir, safetyDir);
        } catch (Exception safetyEx) {
            deleteDirectoryQuietly(stagingSafetyDir);
            return new RestoreResult(false, normalizedBackup, null, List.of(), false, false, false, false, false,
                    List.of("Pre-restore safety backup failed (nothing changed): " + safetyEx.getMessage()));
        }

        List<String> restored = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        boolean optionsRestored = false;
        boolean omniWheelRestored = false;
        boolean ipnRestored = false;
        boolean xaeroRestored = false;
        boolean emiRestored = false;

        for (String rel : relFiles) {
            try {
                Path src = normalizedBackup.resolve(rel).normalize();
                if (!src.startsWith(normalizedBackup)) {
                    continue;
                }
                Path dst = safeResolve(gameDir, rel);
                copyFileAtomically(src, dst);
                restored.add(rel);
                if ("options.txt".equals(rel)) optionsRestored = true;
                else if ("config/omniwheel/profiles.json".equals(rel)) omniWheelRestored = true;
                else if ("config/inventoryprofilesnext/inventoryprofiles.json".equals(rel)) ipnRestored = true;
                else if ("config/xaero/minimap/profiles/default.cfg".equals(rel)) xaeroRestored = true;
                else if ("config/emi.css".equals(rel)) emiRestored = true;
            } catch (Exception e) {
                errors.add(rel + ": " + e.getMessage());
            }
        }

        Map<String, String> expectedHashes = sourceMeta != null ? sourceMeta.createdFileHashes() : Map.of();
        for (String rel : candidateDeletes) {
            try {
                Path dst = safeResolve(gameDir, rel);
                if (!Files.isRegularFile(dst)) {
                    continue;
                }
                String expectedSha = expectedHashes.get(rel);
                String actualSha = sha256(dst);
                if (expectedSha == null || !expectedSha.equals(actualSha)) {
                    // Protect user's post-apply edits: preserve the active file and report a conflict!
                    errors.add("Kept " + rel + " (edited after apply; not deleted to protect your changes)");
                    continue;
                }
                if (Files.deleteIfExists(dst)) {
                    restored.add(rel);
                    if ("options.txt".equals(rel)) optionsRestored = true;
                    else if ("config/omniwheel/profiles.json".equals(rel)) omniWheelRestored = true;
                    else if ("config/inventoryprofilesnext/inventoryprofiles.json".equals(rel)) ipnRestored = true;
                    else if ("config/xaero/minimap/profiles/default.cfg".equals(rel)) xaeroRestored = true;
                    else if ("config/emi.css".equals(rel)) emiRestored = true;
                }
            } catch (Exception e) {
                errors.add("delete " + rel + ": " + e.getMessage());
            }
        }

        // Update safety metadata with post-restore SHA-256 of any files newly recreated during restore
        Map<String, String> safetyCreatedHashes = new LinkedHashMap<>();
        for (String rel : safetyOriginallyMissing) {
            try {
                Path dst = safeResolve(gameDir, rel);
                if (Files.isRegularFile(dst)) {
                    safetyCreatedHashes.put(rel, sha256(dst));
                }
            } catch (IOException ignored) {
            }
        }
        try {
            writeBackupMeta(safetyDir, safetyEpochMs, "pre_restore", "complete",
                    safetyBackedUp, safetyOriginallyMissing, safetyCreatedHashes);
        } catch (IOException ignored) {
        }

        return new RestoreResult(
                !restored.isEmpty(),
                normalizedBackup,
                safetyDir,
                List.copyOf(restored),
                optionsRestored,
                omniWheelRestored,
                ipnRestored,
                xaeroRestored,
                emiRestored,
                List.copyOf(errors)
        );
    }

    public static void markKeptExisting(Path gameDir, int revision) throws IOException {
        saveState(gameDir, revision, "kept_personal", false);
    }

    public static int patchOptionsFile(
            Path optionsPath,
            Map<String, String> keybindUpdates,
            Set<String> keysToRemove
    ) throws IOException {
        List<String> lines = Files.isRegularFile(optionsPath)
                ? new ArrayList<>(Files.readAllLines(optionsPath, StandardCharsets.UTF_8))
                : new ArrayList<>();
        Map<String, String> remaining = new LinkedHashMap<>(keybindUpdates);
        List<String> out = new ArrayList<>(lines.size() + remaining.size());
        int changes = 0;

        for (String line : lines) {
            if (line.startsWith("key_")) {
                int colon = line.indexOf(':');
                if (colon > 4) {
                    String keyId = line.substring(4, colon);
                    if (keysToRemove.contains(keyId) && !remaining.containsKey(keyId)) {
                        changes++;
                        continue;
                    }
                    if (remaining.containsKey(keyId)) {
                        String desired = remaining.remove(keyId);
                        String newLine = "key_" + keyId + ":" + desired;
                        if (!newLine.equals(line)) {
                            changes++;
                        }
                        out.add(newLine);
                        continue;
                    }
                }
            }
            out.add(line);
        }

        for (Map.Entry<String, String> entry : remaining.entrySet()) {
            out.add("key_" + entry.getKey() + ":" + entry.getValue());
            changes++;
        }

        if (optionsPath.getParent() != null) {
            Files.createDirectories(optionsPath.getParent());
        }
        atomicWrite(optionsPath, String.join("\n", out) + "\n");
        return changes;
    }

    public static Map<String, String> readCfgEntries(Path cfgPath) {
        Map<String, String> map = new LinkedHashMap<>();
        if (!Files.isRegularFile(cfgPath)) {
            return map;
        }
        try {
            for (String line : Files.readAllLines(cfgPath, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq > 0) {
                    String k = trimmed.substring(0, eq).trim();
                    String v = trimmed.substring(eq + 1).trim();
                    if (!k.isEmpty()) {
                        map.put(k, v);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return map;
    }

    public static int patchCfgFile(Path cfgPath, Map<String, String> updates) throws IOException {
        if (!Files.isRegularFile(cfgPath) || updates.isEmpty()) {
            return 0;
        }
        List<String> lines = new ArrayList<>(Files.readAllLines(cfgPath, StandardCharsets.UTF_8));
        Map<String, String> remaining = new LinkedHashMap<>(updates);
        List<String> out = new ArrayList<>(lines.size() + remaining.size());
        int changes = 0;

        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    String key = line.substring(0, eq).trim();
                    if (remaining.containsKey(key)) {
                        String desired = remaining.remove(key);
                        int indentLen = 0;
                        while (indentLen < line.length() && Character.isWhitespace(line.charAt(indentLen))) {
                            indentLen++;
                        }
                        String indent = line.substring(0, indentLen);
                        String newLine = indent + key + " = " + desired;
                        if (!newLine.equals(line)) {
                            changes++;
                        }
                        out.add(newLine);
                        continue;
                    }
                }
            }
            out.add(line);
        }

        for (Map.Entry<String, String> entry : remaining.entrySet()) {
            out.add(entry.getKey() + " = " + entry.getValue());
            changes++;
        }

        if (changes > 0) {
            atomicWrite(cfgPath, String.join("\n", out) + "\n");
        }
        return changes;
    }

    public static Map<String, String> readCssEntries(Path cssPath) {
        Map<String, String> map = new LinkedHashMap<>();
        if (!Files.isRegularFile(cssPath)) {
            return map;
        }
        try {
            boolean inBlockComment = false;
            for (String line : Files.readAllLines(cssPath, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (inBlockComment) {
                    int end = trimmed.indexOf("*/");
                    if (end >= 0) {
                        inBlockComment = false;
                        trimmed = trimmed.substring(end + 2).trim();
                    } else {
                        continue;
                    }
                }
                if (trimmed.startsWith("/*")) {
                    int end = trimmed.indexOf("*/", 2);
                    if (end < 0) {
                        inBlockComment = true;
                        continue;
                    }
                    trimmed = trimmed.substring(end + 2).trim();
                }
                if (trimmed.isEmpty() || trimmed.startsWith("*") || trimmed.startsWith("#")
                        || trimmed.startsWith("//") || trimmed.equals("{") || trimmed.equals("}")) {
                    continue;
                }
                int colon = trimmed.indexOf(':');
                int semi = trimmed.lastIndexOf(';');
                if (colon > 0 && semi > colon) {
                    String k = trimmed.substring(0, colon).trim();
                    String v = trimmed.substring(colon + 1, semi).trim();
                    if (!k.isEmpty()) {
                        map.put(k, v);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return map;
    }

    public static int patchCssFile(Path cssPath, Map<String, String> updates) throws IOException {
        if (!Files.isRegularFile(cssPath) || updates.isEmpty()) {
            return 0;
        }
        List<String> lines = new ArrayList<>(Files.readAllLines(cssPath, StandardCharsets.UTF_8));
        Map<String, String> remaining = new LinkedHashMap<>(updates);
        List<String> out = new ArrayList<>(lines.size() + remaining.size());
        int changes = 0;
        boolean inBlockComment = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (inBlockComment) {
                if (trimmed.contains("*/")) {
                    inBlockComment = false;
                }
                out.add(line);
                continue;
            }
            if (trimmed.startsWith("/*")) {
                if (!trimmed.contains("*/")) {
                    inBlockComment = true;
                }
                out.add(line);
                continue;
            }
            if (!trimmed.isEmpty() && !trimmed.startsWith("*") && !trimmed.startsWith("#") && !trimmed.startsWith("//")) {
                int colon = line.indexOf(':');
                int semi = line.lastIndexOf(';');
                if (colon > 0 && semi > colon) {
                    String key = line.substring(0, colon).trim();
                    if (remaining.containsKey(key)) {
                        String desired = remaining.remove(key);
                        int indentLen = 0;
                        while (indentLen < line.length() && Character.isWhitespace(line.charAt(indentLen))) {
                            indentLen++;
                        }
                        String indent = line.substring(0, indentLen);
                        String trailing = line.substring(semi + 1);
                        String newLine = indent + key + ": " + desired + ";" + trailing;
                        if (!newLine.equals(line)) {
                            changes++;
                        }
                        out.add(newLine);
                        continue;
                    }
                }
            }
            out.add(line);
        }

        if (!remaining.isEmpty()) {
            int insertIdx = -1;
            for (int i = 0; i < out.size(); i++) {
                if (out.get(i).trim().startsWith("#general")) {
                    insertIdx = i + 1;
                    break;
                }
            }
            if (insertIdx >= 0) {
                for (Map.Entry<String, String> entry : remaining.entrySet()) {
                    out.add(insertIdx++, "\t" + entry.getKey() + ": " + entry.getValue() + ";");
                    changes++;
                }
            } else {
                out.add("#general {");
                for (Map.Entry<String, String> entry : remaining.entrySet()) {
                    out.add("\t" + entry.getKey() + ": " + entry.getValue() + ";");
                    changes++;
                }
                out.add("}");
            }
        }

        if (changes > 0) {
            atomicWrite(cssPath, String.join("\n", out) + "\n");
        }
        return changes;
    }

    /**
     * Formats a raw Minecraft/NeoForge keybind string (e.g. {@code key.keyboard.v:ALT}) into
     * a crisp player-friendly display string (e.g. {@code Alt+V}).
     */
    public static String formatKeybindDisplay(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "Not set";
        }
        if ("key.keyboard.unknown".equals(raw)) {
            return "Unbound";
        }
        int colon = raw.indexOf(':');
        String keyPart = colon >= 0 ? raw.substring(0, colon) : raw;
        String modPart = colon >= 0 ? raw.substring(colon + 1) : "";

        String modPrefix = switch (modPart.toUpperCase(Locale.ROOT)) {
            case "ALT" -> "Alt+";
            case "CONTROL" -> "Ctrl+";
            case "CONTROL_OR_COMMAND" -> "Ctrl/Cmd+";
            case "SHIFT" -> "Shift+";
            default -> "";
        };

        String keyName;
        if (keyPart.startsWith("key.keyboard.")) {
            String token = keyPart.substring("key.keyboard.".length());
            keyName = switch (token) {
                case "unknown" -> "Unbound";
                case "comma" -> ",";
                case "period" -> ".";
                case "slash" -> "/";
                case "backslash" -> "\\";
                case "semicolon" -> ";";
                case "apostrophe" -> "'";
                case "minus" -> "-";
                case "equal" -> "=";
                case "left.bracket" -> "[";
                case "right.bracket" -> "]";
                case "grave.accent" -> "`";
                case "left.shift" -> "L-Shift";
                case "right.shift" -> "R-Shift";
                case "left.control" -> "L-Ctrl";
                case "right.control" -> "R-Ctrl";
                case "left.alt" -> "L-Alt";
                case "right.alt" -> "R-Alt";
                case "page.up" -> "PgUp";
                case "page.down" -> "PgDn";
                case "space" -> "Space";
                case "tab" -> "Tab";
                case "enter" -> "Enter";
                case "escape" -> "Esc";
                case "delete" -> "Del";
                case "backspace" -> "Bksp";
                case "insert" -> "Ins";
                case "home" -> "Home";
                case "end" -> "End";
                case "up" -> "Up";
                case "down" -> "Down";
                case "left" -> "Left";
                case "right" -> "Right";
                default -> {
                    if (token.startsWith("keypad.")) {
                        yield "Num " + token.substring("keypad.".length()).toUpperCase(Locale.ROOT);
                    }
                    yield token.length() <= 3
                            ? token.toUpperCase(Locale.ROOT)
                            : Character.toUpperCase(token.charAt(0)) + token.substring(1).replace('.', ' ');
                }
            };
        } else if (keyPart.startsWith("key.mouse.")) {
            String token = keyPart.substring("key.mouse.".length());
            keyName = switch (token) {
                case "left" -> "Left Click";
                case "right" -> "Right Click";
                case "middle" -> "Middle Click";
                default -> "Mouse " + token;
            };
        } else {
            keyName = keyPart;
        }
        return modPrefix + keyName;
    }

    public static String formatCfgValueDisplay(String key, String raw) {
        if (raw == null || raw.isEmpty()) {
            return "Default";
        }
        if ("radar_main_entity".equals(key)) {
            return switch (raw.trim()) {
                case "0" -> "Crosshair (0)";
                case "1" -> "Dot (1)";
                case "2" -> "Arrow (2)";
                default -> raw;
            };
        }
        if ("index-source".equals(key)) {
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "creative" -> "Creative Tabs";
                case "creative-plus-registered" -> "Creative + Reg.";
                case "registered" -> "Mod A-Z";
                default -> raw;
            };
        }
        return raw;
    }

    private static CategoryPlan planCategory(
            Path gameDir,
            CategorySpec spec,
            Map<String, String> localOptions,
            boolean hasLiveKeybinds,
            Map<String, String> liveKeybinds,
            Map<String, String> liveCfg
    ) {
        Map<String, String> keybindChanges = new LinkedHashMap<>();
        Set<String> keysToRemove = new LinkedHashSet<>();
        Map<String, String> cfgChanges = new LinkedHashMap<>();
        List<String> previews = new ArrayList<>();
        List<EntryPlan> entryPlans = new ArrayList<>();
        int preservedCustom = 0;
        boolean fileChangeNeeded = false;

        switch (spec.kind()) {
            case "keybind_add", "keybind_remap", "keybind_sync" -> {
                for (KeybindEntry entry : spec.entries()) {
                    String effectiveMode = !entry.mode().isEmpty()
                            ? entry.mode()
                            : ("keybind_remap".equals(spec.kind()) ? "remap" : "add");
                    boolean entryDefaultSel = entry.defaultSelected() != null
                            ? entry.defaultSelected()
                            : spec.defaultSelected();
                    boolean isOptional = !entryDefaultSel;
                    boolean entryApplyMissing = entry.applyWhenMissing() != null
                            ? entry.applyWhenMissing()
                            : spec.applyWhenMissing();
                    int rev = entry.addedInRevision();

                    String current = localOptions.get(entry.key());
                    String curDisp = formatKeybindDisplay(current);
                    String tgtDisp = formatKeybindDisplay(entry.value());

                    if ("add".equals(effectiveMode)) {
                        boolean absentAlreadyUnbound = current == null
                                && "key.keyboard.unknown".equals(entry.value())
                                && (hasLiveKeybinds
                                        ? !liveKeybinds.containsKey(entry.key())
                                        : (entry.expectedDefaults().size() == 1
                                                && "key.keyboard.unknown".equals(entry.expectedDefaults().get(0))));
                        if (Objects.equals(current, entry.value()) || absentAlreadyUnbound) {
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    absentAlreadyUnbound ? "Unbound" : curDisp, tgtDisp,
                                    EntryStatus.UP_TO_DATE, false, rev, isOptional, entry.allowedValues()));
                            continue;
                        }
                        boolean isUnsetOrDefault = current == null
                                || ("key.keyboard.unknown".equals(current) && !"key.keyboard.unknown".equals(entry.value()))
                                || entry.expectedDefaults().contains(current);
                        if (isUnsetOrDefault) {
                            keybindChanges.put(entry.key(), entry.value());
                            previews.add("+ " + entry.label() + " (" + curDisp + " -> " + tgtDisp + ")");
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.SAFE_UPDATE, entryDefaultSel, rev, isOptional, entry.allowedValues()));
                        } else {
                            preservedCustom++;
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.CUSTOM_DIFF, false, rev, isOptional, entry.allowedValues()));
                        }
                    } else {
                        if (Objects.equals(current, entry.value())) {
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.UP_TO_DATE, false, rev, isOptional, entry.allowedValues()));
                            continue;
                        }
                        boolean matchesOld = (current == null && entryApplyMissing)
                                || (current != null && entry.onlyIfCurrentIn().contains(current));
                        if (matchesOld) {
                            keybindChanges.put(entry.key(), entry.value());
                            previews.add("~ " + entry.label() + " (" + curDisp + " -> " + tgtDisp + ")");
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.SAFE_UPDATE, entryDefaultSel, rev, isOptional, entry.allowedValues()));
                        } else if (current != null) {
                            preservedCustom++;
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), current, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.CUSTOM_DIFF, false, rev, isOptional, entry.allowedValues()));
                        } else {
                            entryPlans.add(new EntryPlan(
                                    entry.key(), entry.label(), entry.key(), null, entry.value(),
                                    curDisp, tgtDisp, EntryStatus.UP_TO_DATE, false, rev, isOptional, entry.allowedValues()));
                        }
                    }
                }
                for (String dead : spec.removeKeys()) {
                    if (localOptions.containsKey(dead)) {
                        keysToRemove.add(dead);
                        String cur = localOptions.get(dead);
                        previews.add("- Remove obsolete " + dead);
                        entryPlans.add(new EntryPlan(
                                "remove:" + dead, "Remove obsolete: " + dead, dead, cur, "",
                                formatKeybindDisplay(cur), "Removed", EntryStatus.OBSOLETE_REMOVE,
                                spec.defaultSelected(), spec.addedInRevision(), !spec.defaultSelected(), List.of()));
                    }
                }
            }
            case "omniwheel_merge" -> {
                try {
                    Path src = safeResolve(gameDir, spec.sourceRelativePath());
                    Path dst = safeResolve(gameDir, spec.targetRelativePath());
                    boolean exists = Files.isRegularFile(dst);
                    if (isOmniWheelMergeNeeded(src, dst, spec.managedProfileId())) {
                        fileChangeNeeded = true;
                        String profileLabel = formatOmniWheelProfileLabel(src, spec.managedProfileId());
                        String curDisp = exists ? "Older / modified profile" : "Not installed";
                        String tgtDisp = "ReForging '" + spec.managedProfileId() + "' (keeps custom profiles)";
                        previews.add(exists
                                ? "~ Smart-merge profile '" + spec.managedProfileId() + "' (keeps custom profiles)"
                                : "+ Install ReForging OmniWheel profile (" + spec.managedProfileId() + ")");
                        entryPlans.add(new EntryPlan(
                                "omniwheel:" + spec.managedProfileId(),
                                profileLabel,
                                spec.targetRelativePath(),
                                curDisp, spec.managedProfileId(),
                                curDisp, tgtDisp, EntryStatus.SAFE_UPDATE,
                                spec.defaultSelected(), spec.addedInRevision(), !spec.defaultSelected(), List.of()));
                    } else {
                        String profileLabel = formatOmniWheelProfileLabel(src, spec.managedProfileId());
                        entryPlans.add(new EntryPlan(
                                "omniwheel:" + spec.managedProfileId(),
                                profileLabel,
                                spec.targetRelativePath(),
                                spec.managedProfileId(), spec.managedProfileId(),
                                "Up to date", "Up to date", EntryStatus.UP_TO_DATE,
                                false, spec.addedInRevision(), !spec.defaultSelected(), List.of()));
                    }
                } catch (Exception ignored) {
                }
            }
            case "file_preset" -> {
                try {
                    Path src = safeResolve(gameDir, spec.sourceRelativePath());
                    Path dst = safeResolve(gameDir, spec.targetRelativePath());
                    if (Files.isRegularFile(src)) {
                        boolean exists = Files.isRegularFile(dst);
                        boolean differs = !exists || !filesMatchPreset(src, dst);
                        String curDisp = exists ? (differs ? "Local config differs" : "Matches pack preset") : "Not installed";
                        String tgtDisp = exists ? "Pack Preset (replaces file)" : "Pack Preset (" + dst.getFileName() + ")";
                        if (differs) {
                            if (!exists) {
                                fileChangeNeeded = true;
                                previews.add("+ Install " + spec.targetRelativePath());
                                entryPlans.add(new EntryPlan(
                                        "preset:" + spec.targetRelativePath(),
                                        spec.detailTitle(),
                                        spec.targetRelativePath(),
                                        curDisp, tgtDisp,
                                        curDisp, tgtDisp, EntryStatus.SAFE_UPDATE,
                                        spec.defaultSelected(), spec.addedInRevision(), !spec.defaultSelected(), List.of()));
                            } else {
                                // Existing local preset differs semantically: treat as CUSTOM_DIFF so manual mode
                                // protects personal keys/locked slots/GUI tweaks unless explicitly overridden (or Auto-Sync).
                                preservedCustom++;
                                entryPlans.add(new EntryPlan(
                                        "preset:" + spec.targetRelativePath(),
                                        spec.detailTitle(),
                                        spec.targetRelativePath(),
                                        curDisp, tgtDisp,
                                        curDisp, tgtDisp, EntryStatus.CUSTOM_DIFF,
                                        false, spec.addedInRevision(), true, List.of()));
                            }
                        } else {
                            entryPlans.add(new EntryPlan(
                                    "preset:" + spec.targetRelativePath(),
                                    spec.detailTitle(),
                                    spec.targetRelativePath(),
                                    curDisp, tgtDisp,
                                    curDisp, curDisp, EntryStatus.UP_TO_DATE,
                                    false, spec.addedInRevision(), !spec.defaultSelected(), List.of()));
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            case "cfg_merge" -> {
                try {
                    if (!spec.targetRelativePath().isEmpty()) {
                        Path dst = safeResolve(gameDir, spec.targetRelativePath());
                        boolean fileExists = Files.isRegularFile(dst);
                        Map<String, String> localCfg = new LinkedHashMap<>(readCfgEntries(dst));
                        if (liveCfg != null && !liveCfg.isEmpty()) {
                            localCfg.putAll(liveCfg);
                        }
                        if (fileExists || spec.applyWhenMissing()) {
                            for (KeybindEntry entry : spec.entries()) {
                                String current = localCfg.get(entry.key());
                                String curDisp = formatCfgValueDisplay(entry.key(), current);
                                String tgtDisp = formatCfgValueDisplay(entry.key(), entry.value());
                                int rev = entry.addedInRevision();
                                if (Objects.equals(current, entry.value())) {
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.UP_TO_DATE,
                                            false, rev, false, entry.allowedValues()));
                                    continue;
                                }
                                boolean matchesOld = (current == null && spec.applyWhenMissing())
                                        || (current != null && (entry.onlyIfCurrentIn().isEmpty() || entry.onlyIfCurrentIn().contains(current)));
                                if (matchesOld) {
                                    cfgChanges.put(entry.key(), entry.value());
                                    previews.add("~ " + entry.label() + " (" + curDisp + " -> " + tgtDisp + ")");
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.SAFE_UPDATE,
                                            spec.defaultSelected(), rev, !spec.defaultSelected(), entry.allowedValues()));
                                } else if (current != null) {
                                    preservedCustom++;
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.CUSTOM_DIFF,
                                            false, rev, false, entry.allowedValues()));
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            case "css_merge" -> {
                try {
                    if (!spec.targetRelativePath().isEmpty()) {
                        Path dst = safeResolve(gameDir, spec.targetRelativePath());
                        boolean fileExists = Files.isRegularFile(dst);
                        Map<String, String> localCss = new LinkedHashMap<>(readCssEntries(dst));
                        if (liveCfg != null && !liveCfg.isEmpty()) {
                            localCss.putAll(liveCfg);
                        }
                        if (fileExists || spec.applyWhenMissing()) {
                            for (KeybindEntry entry : spec.entries()) {
                                String current = localCss.get(entry.key());
                                String curDisp = formatCfgValueDisplay(entry.key(), current);
                                String tgtDisp = formatCfgValueDisplay(entry.key(), entry.value());
                                int rev = entry.addedInRevision();
                                if (Objects.equals(current, entry.value())) {
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.UP_TO_DATE,
                                            false, rev, false, entry.allowedValues()));
                                    continue;
                                }
                                boolean matchesOld = (current == null && spec.applyWhenMissing())
                                        || (current != null
                                        && (entry.onlyIfCurrentIn().isEmpty() || entry.onlyIfCurrentIn().contains(current)));
                                if (matchesOld) {
                                    cfgChanges.put(entry.key(), entry.value());
                                    previews.add((fileExists ? "~ " : "+ ") + entry.label() + " (" + curDisp + " -> " + tgtDisp + ")");
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.SAFE_UPDATE,
                                            spec.defaultSelected(), rev, !spec.defaultSelected(), entry.allowedValues()));
                                } else if (current != null) {
                                    preservedCustom++;
                                    entryPlans.add(new EntryPlan(
                                            entry.key(), entry.label(), entry.key(), current, entry.value(),
                                            curDisp, tgtDisp, EntryStatus.CUSTOM_DIFF,
                                            false, rev, false, entry.allowedValues()));
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            default -> {
                // Unknown category kind ignored cleanly
            }
        }

        // Order entries for readability: newest recommended SAFE_UPDATE -> optional SAFE_UPDATE -> OBSOLETE_REMOVE -> CUSTOM_DIFF -> UP_TO_DATE
        entryPlans.sort(Comparator.comparingInt((EntryPlan e) -> switch (e.status()) {
            case SAFE_UPDATE -> e.optional() ? 1 : 0;
            case OBSOLETE_REMOVE -> 2;
            case CUSTOM_DIFF -> 3;
            case UP_TO_DATE -> 4;
        }).thenComparing(Comparator.comparingInt(EntryPlan::addedInRevision).reversed()));

        int count = keybindChanges.size() + keysToRemove.size() + cfgChanges.size() + (fileChangeNeeded ? 1 : 0);
        return new CategoryPlan(
                spec,
                count,
                preservedCustom,
                List.copyOf(previews),
                Collections.unmodifiableMap(keybindChanges),
                Collections.unmodifiableSet(keysToRemove),
                fileChangeNeeded,
                Collections.unmodifiableMap(cfgChanges),
                List.copyOf(entryPlans)
        );
    }

    static String formatOmniWheelProfileLabel(Path srcPath, String managedProfileId) {
        try {
            if (Files.isRegularFile(srcPath) && !managedProfileId.isEmpty()) {
                JsonObject srcRoot = JsonParser.parseString(Files.readString(srcPath, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject srcProfile = findProfileById(srcRoot, managedProfileId);
                if (srcProfile != null && srcProfile.has("wheels") && srcProfile.get("wheels").isJsonArray()) {
                    JsonArray wheels = srcProfile.getAsJsonArray("wheels");
                    int wheelCount = wheels.size();
                    int actionCount = 0;
                    for (JsonElement wEl : wheels) {
                        if (!wEl.isJsonObject()) continue;
                        JsonObject wObj = wEl.getAsJsonObject();
                        if (!wObj.has("entries") || !wObj.get("entries").isJsonArray()) continue;
                        for (JsonElement eEl : wObj.getAsJsonArray("entries")) {
                            if (!eEl.isJsonObject()) continue;
                            JsonObject eObj = eEl.getAsJsonObject();
                            if (eObj.has("action") && eObj.get("action").isJsonObject()) {
                                if ("keybind".equals(getString(eObj.getAsJsonObject("action"), "type", ""))) {
                                    actionCount++;
                                }
                            }
                        }
                    }
                    return "ReForging Controls Profile (" + wheelCount + " Wheels \u00b7 " + actionCount + " Actions)";
                }
            }
        } catch (Exception ignored) {
        }
        return "ReForging Controls Profile";
    }

    static boolean isOmniWheelMergeNeeded(Path srcPath, Path dstPath, String managedProfileId) throws IOException {
        if (!Files.isRegularFile(srcPath) || managedProfileId.isEmpty()) {
            return false;
        }
        JsonObject srcRoot = JsonParser.parseString(Files.readString(srcPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject srcProfile = findProfileById(srcRoot, managedProfileId);
        if (srcProfile == null) {
            return false;
        }
        if (!Files.isRegularFile(dstPath)) {
            return true;
        }
        JsonObject dstRoot;
        try {
            dstRoot = JsonParser.parseString(Files.readString(dstPath, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception malformed) {
            return false;
        }
        JsonObject existing = findProfileById(dstRoot, managedProfileId);
        return existing == null || !existing.equals(srcProfile);
    }

    static boolean mergeOmniWheelProfiles(
            Path srcPath,
            Path dstPath,
            String managedProfileId,
            boolean activateIfDefault
    ) throws IOException {
        if (!Files.isRegularFile(srcPath) || managedProfileId.isEmpty()) {
            return false;
        }
        JsonObject srcRoot = JsonParser.parseString(Files.readString(srcPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject srcProfile = findProfileById(srcRoot, managedProfileId);
        if (srcProfile == null) {
            return false;
        }

        if (!Files.isRegularFile(dstPath)) {
            Files.createDirectories(dstPath.getParent());
            atomicWrite(dstPath, GSON.toJson(srcRoot) + "\n");
            return true;
        }

        JsonObject dstRoot = JsonParser.parseString(Files.readString(dstPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray dstProfiles = dstRoot.has("profiles") && dstRoot.get("profiles").isJsonArray()
                ? dstRoot.getAsJsonArray("profiles")
                : new JsonArray();
        JsonArray mergedProfiles = new JsonArray();
        boolean replaced = false;
        for (JsonElement el : dstProfiles) {
            if (el.isJsonObject() && managedProfileId.equals(getString(el.getAsJsonObject(), "id", ""))) {
                mergedProfiles.add(srcProfile.deepCopy());
                replaced = true;
            } else {
                mergedProfiles.add(el);
            }
        }
        if (!replaced) {
            mergedProfiles.add(srcProfile.deepCopy());
        }
        dstRoot.add("profiles", mergedProfiles);
        if (!dstRoot.has("formatVersion")) {
            dstRoot.addProperty("formatVersion", getInt(srcRoot, "formatVersion", 2));
        }

        String currentActive = getString(dstRoot, "activeProfileId", "");
        boolean isStockOrEmpty = currentActive.isEmpty()
                || "default".equals(currentActive)
                || managedProfileId.equals(currentActive);
        if (activateIfDefault && isStockOrEmpty) {
            dstRoot.addProperty("activeProfileId", managedProfileId);
        }

        Files.createDirectories(dstPath.getParent());
        atomicWrite(dstPath, GSON.toJson(dstRoot) + "\n");
        return true;
    }

    private static JsonObject findProfileById(JsonObject root, String profileId) {
        if (!root.has("profiles") || !root.get("profiles").isJsonArray()) {
            return null;
        }
        for (JsonElement el : root.getAsJsonArray("profiles")) {
            if (el.isJsonObject() && profileId.equals(getString(el.getAsJsonObject(), "id", ""))) {
                return el.getAsJsonObject();
            }
        }
        return null;
    }

    public static Map<String, String> readOptionsKeybinds(Path optionsPath) {
        Map<String, String> map = new LinkedHashMap<>();
        if (!Files.isRegularFile(optionsPath)) {
            return map;
        }
        try {
            for (String line : Files.readAllLines(optionsPath, StandardCharsets.UTF_8)) {
                if (line.startsWith("key_")) {
                    int colon = line.indexOf(':');
                    if (colon > 4) {
                        map.put(line.substring(4, colon), line.substring(colon + 1));
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return map;
    }

    private static ApplyResult emptyErrorResult(String error) {
        return new ApplyResult(false, 0, 0, 0, 0,
                Map.of(), Set.of(), false, Set.of(), null, List.of(error), List.of(), Map.of());
    }

    private static Path safeResolve(Path gameDir, String relative) throws IOException {
        Path normalizedBase = gameDir.toAbsolutePath().normalize();
        Path resolved = normalizedBase.resolve(relative).normalize();
        if (!resolved.startsWith(normalizedBase)) {
            throw new IOException("Path escapes game directory: " + relative);
        }
        return resolved;
    }

    private record BackupMeta(
            long createdAtEpochMs,
            String purpose,
            String status,
            List<String> backedUpFiles,
            List<String> originallyMissing,
            Map<String, String> createdFileHashes
    ) {}

    private static synchronized long nextBackupEpochMs() {
        long now = System.currentTimeMillis();
        if (now <= lastBackupEpochMs) {
            now = lastBackupEpochMs + 1L;
        }
        lastBackupEpochMs = now;
        return now;
    }

    private static Path createBackupDir(Path gameDir, String suffixTag) {
        String baseStamp = BACKUP_STAMP.format(Instant.now());
        String stamp = (suffixTag == null || suffixTag.isEmpty()) ? baseStamp : (baseStamp + "-" + suffixTag);
        Path base = gameDir.resolve(BACKUPS_RELATIVE_DIR);
        Path dir = base.resolve(stamp);
        int suffix = 1;
        while (Files.exists(dir)) {
            dir = base.resolve(stamp + "-" + suffix++);
        }
        return dir;
    }

    private static void writeBackupMeta(
            Path backupDir,
            long createdAtEpochMs,
            String purpose,
            String status,
            List<String> backedUpFiles,
            List<String> originallyMissing,
            Map<String, String> createdFileHashes
    ) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 2);
        root.addProperty("createdAtEpochMs", createdAtEpochMs);
        root.addProperty("purpose", purpose == null ? "apply" : purpose);
        root.addProperty("status", status == null ? "complete" : status);
        JsonArray bArr = new JsonArray();
        for (String f : backedUpFiles) bArr.add(f);
        root.add("backedUpFiles", bArr);
        JsonArray mArr = new JsonArray();
        for (String f : originallyMissing) mArr.add(f);
        root.add("originallyMissing", mArr);
        JsonObject hObj = new JsonObject();
        for (Map.Entry<String, String> e : createdFileHashes.entrySet()) {
            hObj.addProperty(e.getKey(), e.getValue());
        }
        root.add("createdFileHashes", hObj);
        atomicWrite(backupDir.resolve(BACKUP_META_FILE), GSON.toJson(root) + "\n");
    }

    private static BackupMeta readBackupMeta(Path backupDir) {
        Path metaPath = backupDir.resolve(BACKUP_META_FILE);
        if (!Files.isRegularFile(metaPath)) {
            return null;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(metaPath, StandardCharsets.UTF_8)).getAsJsonObject();
            long epoch = o.has("createdAtEpochMs") && o.get("createdAtEpochMs").isJsonPrimitive()
                    ? o.get("createdAtEpochMs").getAsLong() : 0L;
            String purpose = getString(o, "purpose", "apply");
            String status = getString(o, "status", "complete");
            List<String> backedUp = getStringList(o, "backedUpFiles");
            List<String> missing = new ArrayList<>(getStringList(o, "originallyMissing"));
            // Backwards-compatibility with v1 schema's "createdFiles" field
            for (String legacyCreated : getStringList(o, "createdFiles")) {
                if (!missing.contains(legacyCreated)) missing.add(legacyCreated);
            }
            Map<String, String> hashes = new LinkedHashMap<>();
            if (o.has("createdFileHashes") && o.get("createdFileHashes").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("createdFileHashes").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        hashes.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
            return new BackupMeta(epoch, purpose, status, List.copyOf(backedUp), List.copyOf(missing),
                    Collections.unmodifiableMap(hashes));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void moveDirectoryAtomically(Path srcDir, Path dstDir) throws IOException {
        try {
            Files.move(srcDir, dstDir, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException atomicUnsupported) {
            Files.move(srcDir, dstDir);
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private static long readDirMtimeMs(Path dir) {
        try {
            return Files.getLastModifiedTime(dir).toMillis();
        } catch (IOException ignored) {
            return 0L;
        }
    }

    private static void backupIfExists(Path gameDir, Path target, Path backupDir) throws IOException {
        if (!Files.isRegularFile(target)) {
            return;
        }
        Path rel = gameDir.toAbsolutePath().normalize().relativize(target.toAbsolutePath().normalize());
        Path dst = backupDir.resolve(rel);
        copyFileAtomically(target, dst);
    }

    private static boolean filesMatchPreset(Path src, Path dst) throws IOException {
        String name = src.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".json")) {
            try {
                JsonElement a = JsonParser.parseString(Files.readString(src, StandardCharsets.UTF_8));
                JsonElement b = JsonParser.parseString(Files.readString(dst, StandardCharsets.UTF_8));
                return Objects.equals(a, b);
            } catch (Exception malformed) {
                return false;
            }
        }
        return sha256(src).equals(sha256(dst));
    }

    private static void copyFileAtomically(Path src, Path dst) throws IOException {
        atomicWriteBytes(dst, Files.readAllBytes(src));
    }

    private static void atomicWrite(Path target, String content) throws IOException {
        atomicWriteBytes(target, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void atomicWriteBytes(Path target, byte[] bytes) throws IOException {
        Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent, "." + target.getFileName() + ".", ".reforging.tmp");
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException atomicUnsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
        }
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(Files.readAllBytes(file)));
        } catch (Exception e) {
            throw new IOException("SHA-256 failed", e);
        }
    }

    private static String getString(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int getInt(JsonObject o, String key, int fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsInt() : fallback;
    }

    private static boolean getBoolean(JsonObject o, String key, boolean fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : fallback;
    }

    private static List<String> getStringList(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonElement el : o.getAsJsonArray(key)) {
            if (el.isJsonPrimitive()) {
                list.add(el.getAsString());
            }
        }
        return list;
    }
}
