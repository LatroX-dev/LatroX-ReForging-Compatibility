package net.latrox.reforging.defaultssync;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Modern 2-column Master-Detail Pack Settings Manager for ReForging (Companion 1.0.24+).
 *
 * <p>Design:
 * <ul>
 *   <li>Top 2-mode bar: <b>Always Use Pack Settings (Recommended)</b> (auto-applies all pack defaults
 *       now &amp; automatically on every future update with backup) vs <b>Custom Selection</b>.</li>
 *   <li>Left column: clean Mod/System names only ({@code Keybinds}, {@code OmniWheel},
 *       {@code Inventory Profiles Next}, {@code Xaero's Minimap}, {@code EMI}) with tri-state checkboxes.</li>
 *   <li>Right column: detailed heading, description, per-entry diff inspector, direct in-game value
 *       cycler for multi-choice mod settings (e.g. Xaero Arrow/Dot/Crosshair, EMI Mod/Creative sort),
 *       and quick jump to Minecraft Key Binds for custom rebinding.</li>
 *   <li>Startup prompt mode shows only new changes since the player's last reviewed revision by default
 *       (with a 1-click toggle to view all pack settings) and records {@code reviewedRevision} on exit
 *       so each revision prompts strictly at most once.</li>
 * </ul>
 */
public final class DefaultsSyncScreen extends Screen {
    private static final int CAT_ROW_H = 36;
    private static final int ENTRY_ROW_H = 30;
    private static final int SCROLL_STEP = 20;

    // Color palette (obsidian slate + cyan/emerald/amber accents)
    private static final int COL_BG = 0xEA0F141D;
    private static final int COL_HEADER = 0xFF161E2B;
    private static final int COL_PANE = 0xCC131A25;
    private static final int COL_BORDER = 0xFF2B3B50;
    private static final int COL_BORDER_SUBTLE = 0xFF212E40;
    private static final int COL_ROW_ODD = 0xAA17202E;
    private static final int COL_ROW_EVEN = 0x88141C28;
    private static final int COL_ROW_HOVER = 0xCC213146;
    private static final int COL_ROW_ACTIVE = 0xEE1D2D42;
    private static final int COL_ACCENT_CYAN = 0xFF47C5E8;
    private static final int COL_GREEN = 0xFF5CE092;
    private static final int COL_AMBER = 0xFFF2B94B;
    private static final int COL_CORAL = 0xFFFF7B7B;
    private static final int COL_BLUE = 0xFF79B4FF;
    private static final int COL_TEXT_MAIN = 0xFFF0F4FA;
    private static final int COL_TEXT_SUB = 0xFFAAB8CA;
    private static final int COL_TEXT_MUTED = 0xFF6F8096;

    private final Screen parent;
    private final Path gameDir;
    private final boolean startupPrompt;
    private final int initialReviewedRevision;

    private DefaultsSyncEngine.SyncPlan plan;
    private final Map<String, Set<String>> selectedEntries = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> customTargetValues = new LinkedHashMap<>();
    private List<DefaultsSyncEngine.BackupInfo> backups = List.of();

    private boolean autoSyncMode;
    private boolean onlyNewFilter;
    private boolean showSynced;
    private int selectedCategoryIdx = 0;
    private boolean appliedInSession = false;
    private boolean restoreArmed = false;
    private boolean openingChildScreen = false;
    private boolean returningFromChild = false;
    private boolean closeErrorWarnedOnce = false;

    private double catScroll = 0.0;
    private double entryScroll = 0.0;

    private String statusMessage = "";
    private int statusColor = COL_TEXT_SUB;

    // Cached layout rects
    private int panelX, panelY, panelW, panelH;
    private int modeY, modeH, modeAutoX, modeAutoW, modeCustomX, modeCustomW;
    private int leftX, leftY, leftW, leftH;
    private int rightX, rightY, rightW, rightH;
    private int entryListY, entryListH;

    // Interactive widgets
    private Button scopeButton;
    private Button showSyncedButton;
    private Button catSafeButton;
    private Button catCustomButton;
    private Button catClearButton;
    private Button openKeyBindsButton;
    private Button applyButton;
    private Button restoreButton;
    private Button closeButton;

    public DefaultsSyncScreen(
            Screen parent,
            Path gameDir,
            DefaultsSyncEngine.SyncPlan plan,
            boolean startupPrompt
    ) {
        super(Component.literal(plan.manifest().title()));
        this.parent = parent;
        this.gameDir = gameDir;
        this.plan = plan;
        this.startupPrompt = startupPrompt;
        this.initialReviewedRevision = plan.state().reviewedRevision();
        this.backups = DefaultsSyncEngine.listBackups(gameDir);

        // Startup prompt focuses on new changes since the player's last reviewed revision and
        // recommends "Always Use Pack Settings". In-game manager defaults to All Settings + Synced shown.
        boolean hasNewDiffs = initialReviewedRevision > 0 && plan.newDiffsSince(initialReviewedRevision) > 0;
        this.onlyNewFilter = startupPrompt && hasNewDiffs;
        this.showSynced = !startupPrompt;
        this.autoSyncMode = startupPrompt || plan.state().autoApplyPackDefaults();

        applySelectionForCurrentMode();
        pickInitialCategory();
    }

    void setInitialError(String message) {
        if (message != null && !message.isEmpty()) {
            this.statusMessage = message;
            this.statusColor = COL_CORAL;
        }
    }

    private void applySelectionForCurrentMode() {
        selectedEntries.clear();
        customTargetValues.clear();
        for (DefaultsSyncEngine.CategoryPlan cp : plan.categories()) {
            Set<String> set = new LinkedHashSet<>();
            for (DefaultsSyncEngine.EntryPlan ep : cp.entries()) {
                if (autoSyncMode) {
                    // Pack Standard mode selects EVERY actionable entry across ALL categories
                    if (ep.isActionable()) {
                        set.add(ep.id());
                    }
                } else {
                    if (ep.isSafeAction() && ep.selectedByDefault() && matchesScope(ep)) {
                        set.add(ep.id());
                    }
                }
            }
            selectedEntries.put(cp.spec().id(), set);
        }
    }

    /**
     * Transitions cleanly from Auto-Sync mode into Custom Selection mode, dropping Auto mode's
     * blanket CUSTOM_DIFF / out-of-scope selections so personal settings are never silently overwritten.
     */
    private void ensureManualModeFromAuto() {
        if (!this.autoSyncMode) {
            return;
        }
        this.autoSyncMode = false;
        applySelectionForCurrentMode();
    }

    /**
     * After returning from Key Binds, refreshes plan entries while preserving all manual selections
     * and custom overrides that are still valid/actionable.
     */
    private void pruneStaleSelectionsAfterRefresh() {
        if (this.autoSyncMode) {
            applySelectionForCurrentMode();
            return;
        }
        for (DefaultsSyncEngine.CategoryPlan cp : plan.categories()) {
            String catId = cp.spec().id();
            Set<String> existingSel = selectedEntries.computeIfAbsent(catId, k -> new LinkedHashSet<>());
            Map<String, String> existingOv = customTargetValues.getOrDefault(catId, Map.of());
            Map<String, DefaultsSyncEngine.EntryPlan> byId = new LinkedHashMap<>();
            for (DefaultsSyncEngine.EntryPlan ep : cp.entries()) {
                byId.put(ep.id(), ep);
            }
            existingSel.removeIf(id -> {
                DefaultsSyncEngine.EntryPlan ep = byId.get(id);
                if (ep == null) return true;
                boolean hasValidOverride = existingOv.containsKey(id)
                        && !Objects.equals(existingOv.get(id), ep.rawCurrent());
                return !ep.isActionable() && !hasValidOverride;
            });
            Map<String, String> mutableOv = customTargetValues.get(catId);
            if (mutableOv != null) {
                mutableOv.entrySet().removeIf(e -> {
                    DefaultsSyncEngine.EntryPlan ep = byId.get(e.getKey());
                    return ep == null || Objects.equals(e.getValue(), ep.rawCurrent());
                });
            }
        }
    }

    private boolean matchesScope(DefaultsSyncEngine.EntryPlan ep) {
        return !onlyNewFilter || ep.isNewSince(initialReviewedRevision);
    }

    private void pickInitialCategory() {
        List<DefaultsSyncEngine.CategoryPlan> cats = plan.categories();
        for (int i = 0; i < cats.size(); i++) {
            if (countCategoryVisibleActionable(cats.get(i)) > 0) {
                selectedCategoryIdx = i;
                return;
            }
        }
        for (int i = 0; i < cats.size(); i++) {
            if (cats.get(i).hasAnyDiffs()) {
                selectedCategoryIdx = i;
                return;
            }
        }
        selectedCategoryIdx = 0;
    }

    private int countCategoryVisibleActionable(DefaultsSyncEngine.CategoryPlan cat) {
        int n = 0;
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (ep.isActionable() && matchesScope(ep)) {
                n++;
            }
        }
        return n;
    }

    private int countCategorySafeInScope(DefaultsSyncEngine.CategoryPlan cat) {
        int n = 0;
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (ep.isSafeAction() && matchesScope(ep)) {
                n++;
            }
        }
        return n;
    }

    private int countCategoryCustomInScope(DefaultsSyncEngine.CategoryPlan cat) {
        int n = 0;
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (ep.status() == DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF && matchesScope(ep)) {
                n++;
            }
        }
        return n;
    }

    @Override
    protected void init() {
        if (returningFromChild) {
            returningFromChild = false;
            DefaultsSyncEngine.SyncPlan refreshed = DefaultsSyncClient.buildLivePlan(gameDir);
            if (refreshed != null) {
                this.plan = refreshed;
                pruneStaleSelectionsAfterRefresh();
            }
        }

        computeLayout();
        clampScrolls();

        // Top-right filter buttons: [New in <ver> / All Settings] + [Show / Hide Unchanged]
        boolean compact = panelW < 420;
        int syncW = compact ? 72 : 98;
        int scopeW = compact ? 66 : 92;
        int syncX = panelX + panelW - syncW - 8;
        int scopeX = syncX - scopeW - 4;

        String scopeLabel = onlyNewFilter
                ? (compact ? "New" : "New in " + plan.manifest().packVersion())
                : (compact ? "All" : "All Settings");
        this.scopeButton = Button.builder(Component.literal(scopeLabel), b -> {
                    this.onlyNewFilter = !this.onlyNewFilter;
                    this.entryScroll = 0;
                    this.restoreArmed = false;
                    // Pure view filter: preserve in-progress manual selections & custom overrides!
                    pickInitialCategory();
                    this.statusMessage = "";
                    rebuildWidgets();
                })
                .bounds(scopeX, panelY + 8, scopeW, 18)
                .tooltip(Tooltip.create(Component.literal(onlyNewFilter
                        ? "Showing only new changes introduced since your last reviewed version. Click to view all managed pack settings."
                        : "Showing all managed ReForging pack settings across all versions. Click to filter to new changes only.")))
                .build();
        addRenderableWidget(this.scopeButton);

        String unchangedLabel = showSynced
                ? (compact ? "Hide Same" : "Hide Unchanged")
                : (compact ? "Show Same" : "Show Unchanged");
        this.showSyncedButton = Button.builder(Component.literal(unchangedLabel), b -> {
                    this.showSynced = !this.showSynced;
                    this.entryScroll = 0;
                    this.restoreArmed = false;
                    rebuildWidgets();
                })
                .bounds(syncX, panelY + 8, syncW, 18)
                .tooltip(Tooltip.create(Component.literal(showSynced
                        ? "Hide settings that already match the ReForging pack defaults and show only changes."
                        : "Also show settings that already match the ReForging pack defaults (useful to customize them in-game).")))
                .build();
        addRenderableWidget(this.showSyncedButton);

        // Right-pane category quick actions (responsive for small 320x240 logical widths)
        DefaultsSyncEngine.CategoryPlan active = activeCategory();
        boolean isKeybindsCat = active != null
                && ("keybind_sync".equals(active.spec().kind())
                || "keybind_add".equals(active.spec().kind())
                || "keybind_remap".equals(active.spec().kind()));
        int actionY = rightY + computeDescBlockHeight() + 4;
        int miniGap = compact ? 2 : 4;
        int ax = rightX + 6;
        int rightEdge = rightX + rightW - 6;
        int totalActionW = Math.max(80, rightEdge - ax);
        int keyBtnW = isKeybindsCat ? (compact ? Math.min(64, totalActionW / 3) : 104) : 0;
        int availMiniW = Math.max(54, totalActionW - (isKeybindsCat ? keyBtnW + miniGap : 0));
        int miniW = Math.min(78, Math.max(24, (availMiniW - miniGap * 2) / 3));

        this.catSafeButton = Button.builder(Component.literal(compact ? "Safe" : "Safe Only"), b -> selectCategorySafe())
                .bounds(ax, actionY, miniW, 16)
                .tooltip(Tooltip.create(Component.literal(
                        "Select only safe pack updates in this mod category; keep personal changes protected.")))
                .build();
        addRenderableWidget(this.catSafeButton);

        this.catCustomButton = Button.builder(Component.literal(compact ? "+All" : "+ Custom"), b -> selectCategoryAllWithCustom())
                .bounds(ax + miniW + miniGap, actionY, miniW, 16)
                .tooltip(Tooltip.create(Component.literal(
                        "Select all differences in this mod category including overriding your custom values back to pack defaults.")))
                .build();
        addRenderableWidget(this.catCustomButton);

        this.catClearButton = Button.builder(Component.literal("Clear"), b -> clearCategorySelection())
                .bounds(ax + (miniW + miniGap) * 2, actionY, miniW, 16)
                .tooltip(Tooltip.create(Component.literal("Uncheck all entries in this mod category.")))
                .build();
        addRenderableWidget(this.catClearButton);

        if (isKeybindsCat) {
            this.openKeyBindsButton = Button.builder(
                            Component.literal(compact ? "Key Binds" : "Edit Key Binds..."),
                            b -> openKeyBindsChild())
                    .bounds(rightEdge - keyBtnW, actionY, keyBtnW, 16)
                    .tooltip(Tooltip.create(Component.literal(
                            "Open Minecraft's Key Binds screen to rebind any key manually, then return here with live refresh.")))
                    .build();
            addRenderableWidget(this.openKeyBindsButton);
        } else {
            this.openKeyBindsButton = null;
        }

        this.entryListY = actionY + 20;
        int maxEntryBottom = (rightY + rightH) - 4;
        this.entryListH = Math.max(20, maxEntryBottom - this.entryListY);
        clampScrolls();

        // Bottom footer action bar (3 spacious balanced buttons — clamped within panelW)
        int btnY = panelY + panelH - 25;
        int gap = compact ? 4 : 8;
        int btnCount = 3;
        int availW = Math.max(120, panelW - 16);
        int btnW = Math.min(182, Math.max(40, (availW - gap * (btnCount - 1)) / btnCount));
        int totalW = btnW * btnCount + gap * (btnCount - 1);
        int bx = panelX + (panelW - totalW) / 2;

        this.applyButton = Button.builder(Component.literal("Apply"), b -> onApply())
                .bounds(bx, btnY, btnW, 20)
                .build();
        addRenderableWidget(this.applyButton);

        this.restoreButton = Button.builder(Component.literal("Restore Backup"), b -> onRestoreClick())
                .bounds(bx + (btnW + gap), btnY, btnW, 20)
                .build();
        addRenderableWidget(this.restoreButton);

        String closeText = appliedInSession ? "Done" : (startupPrompt ? "Keep Mine" : "Done");
        this.closeButton = Button.builder(Component.literal(closeText), b -> onKeepOrClose())
                .bounds(bx + (btnW + gap) * 2, btnY, btnW, 20)
                .tooltip(Tooltip.create(Component.literal(startupPrompt && !appliedInSession
                        ? "Keep your current settings and do not show this update screen again until the next pack update."
                        : "Close Pack Settings Manager.")))
                .build();
        addRenderableWidget(this.closeButton);

        refreshButtons();
    }

    private void computeLayout() {
        int maxW = Math.max(240, this.width - 8);
        int maxH = Math.max(180, this.height - 8);
        this.panelW = Math.min(640, Math.min(maxW, Math.max(304, this.width - 14)));
        this.panelH = Math.min(394, Math.min(maxH, Math.max(220, this.height - 10)));
        this.panelX = Math.max(4, (this.width - this.panelW) / 2);
        this.panelY = Math.max(4, (this.height - this.panelH) / 2);

        // Top 2-Mode Selector Bar directly below header
        this.modeY = this.panelY + 34;
        this.modeH = this.panelH < 260 ? 22 : 28;
        int modeGap = 6;
        int fullModeW = this.panelW - 16;
        this.modeAutoX = this.panelX + 8;
        this.modeAutoW = (fullModeW - modeGap) * 56 / 100;
        this.modeCustomX = this.modeAutoX + this.modeAutoW + modeGap;
        this.modeCustomW = (this.panelX + this.panelW - 8) - this.modeCustomX;

        int bodyY = this.modeY + this.modeH + 5;
        int bodyBottom = this.panelY + this.panelH - 42;
        int bodyH = Math.max(60, bodyBottom - bodyY);

        this.leftX = this.panelX + 8;
        this.leftY = bodyY;
        int minLeft = this.panelW < 420 ? 88 : 144;
        this.leftW = Math.max(minLeft, Math.min(188, (this.panelW - 22) * 30 / 100));
        this.leftH = bodyH;

        this.rightX = this.leftX + this.leftW + 6;
        this.rightY = bodyY;
        this.rightW = Math.max(120, (this.panelX + this.panelW - 8) - this.rightX);
        this.rightH = bodyH;
    }

    private int maxDescLines() {
        return panelH < 260 ? 1 : 3;
    }

    private int computeDescBlockHeight() {
        DefaultsSyncEngine.CategoryPlan active = activeCategory();
        if (active == null) return 22;
        List<FormattedCharSequence> lines = this.font.split(
                Component.literal(active.spec().description()), Math.max(80, rightW - 16));
        int shown = Math.min(maxDescLines(), Math.max(1, lines.size()));
        return 17 + shown * 10;
    }

    private DefaultsSyncEngine.CategoryPlan activeCategory() {
        if (plan.categories().isEmpty()) return null;
        int idx = Math.max(0, Math.min(selectedCategoryIdx, plan.categories().size() - 1));
        return plan.categories().get(idx);
    }

    private List<DefaultsSyncEngine.EntryPlan> visibleEntries(DefaultsSyncEngine.CategoryPlan cat) {
        if (cat == null) return List.of();
        List<DefaultsSyncEngine.EntryPlan> out = new ArrayList<>();
        Map<String, String> overrides = customTargetValues.getOrDefault(cat.spec().id(), Map.of());
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (!matchesScope(ep) && !overrides.containsKey(ep.id())) {
                continue;
            }
            if (showSynced || ep.isActionable() || overrides.containsKey(ep.id())) {
                out.add(ep);
            }
        }
        return out;
    }

    private void switchToAutoMode() {
        if (this.autoSyncMode) return;
        this.autoSyncMode = true;
        this.restoreArmed = false;
        applySelectionForCurrentMode();
        this.statusMessage = "";
        playClick();
        refreshButtons();
    }

    private void switchToCustomMode(boolean resetToSafe) {
        boolean changed = this.autoSyncMode;
        this.autoSyncMode = false;
        this.restoreArmed = false;
        if (resetToSafe) {
            applySelectionForCurrentMode();
        }
        if (changed) {
            this.statusMessage = "";
            playClick();
        }
        refreshButtons();
    }

    private void selectCategorySafe() {
        DefaultsSyncEngine.CategoryPlan cat = activeCategory();
        if (cat == null) return;
        ensureManualModeFromAuto();
        this.restoreArmed = false;
        customTargetValues.remove(cat.spec().id());
        Set<String> set = selectedEntries.computeIfAbsent(cat.spec().id(), k -> new LinkedHashSet<>());
        set.clear();
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (ep.isSafeAction() && matchesScope(ep)) {
                set.add(ep.id());
            }
        }
        this.statusMessage = "";
        refreshButtons();
    }

    private void selectCategoryAllWithCustom() {
        DefaultsSyncEngine.CategoryPlan cat = activeCategory();
        if (cat == null) return;
        ensureManualModeFromAuto();
        this.restoreArmed = false;
        customTargetValues.remove(cat.spec().id());
        Set<String> set = selectedEntries.computeIfAbsent(cat.spec().id(), k -> new LinkedHashSet<>());
        set.clear();
        for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
            if (ep.isActionable() && matchesScope(ep)) {
                set.add(ep.id());
            }
        }
        this.statusMessage = "";
        refreshButtons();
    }

    private void clearCategorySelection() {
        DefaultsSyncEngine.CategoryPlan cat = activeCategory();
        if (cat == null) return;
        ensureManualModeFromAuto();
        this.restoreArmed = false;
        customTargetValues.remove(cat.spec().id());
        selectedEntries.computeIfAbsent(cat.spec().id(), k -> new LinkedHashSet<>()).clear();
        this.statusMessage = "";
        refreshButtons();
    }

    private void toggleCategoryQuick(DefaultsSyncEngine.CategoryPlan cat) {
        boolean hadSelectionBefore = !selectedEntries.getOrDefault(cat.spec().id(), Set.of()).isEmpty();
        ensureManualModeFromAuto();
        this.restoreArmed = false;
        Set<String> set = selectedEntries.computeIfAbsent(cat.spec().id(), k -> new LinkedHashSet<>());
        if (hadSelectionBefore) {
            set.clear();
            customTargetValues.remove(cat.spec().id());
        } else {
            boolean anySafe = false;
            for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
                if (ep.isSafeAction() && matchesScope(ep)) {
                    set.add(ep.id());
                    anySafe = true;
                }
            }
            if (!anySafe) {
                for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
                    if (ep.isActionable() && matchesScope(ep)) {
                        set.add(ep.id());
                    }
                }
            }
        }
        this.statusMessage = "";
        refreshButtons();
    }

    private void cycleEntryAllowedValue(DefaultsSyncEngine.CategoryPlan cat, DefaultsSyncEngine.EntryPlan ep) {
        List<String> allowed = ep.allowedValues();
        if (allowed == null || allowed.size() < 2) return;

        // Compute current choice BEFORE resetting Auto mode so cycling advances smoothly from the visible value
        Map<String, String> existingOv = customTargetValues.getOrDefault(cat.spec().id(), Map.of());
        String currentChoice = existingOv.getOrDefault(ep.id(),
                selectedEntries.getOrDefault(cat.spec().id(), Set.of()).contains(ep.id())
                        ? ep.rawTarget()
                        : (ep.rawCurrent() != null ? ep.rawCurrent() : ep.rawTarget()));
        int idx = allowed.indexOf(currentChoice);
        String nextVal = allowed.get((idx + 1) % allowed.size());

        // If cycling off pack default while in Auto mode, transition cleanly to safe-only manual selection first
        // so personal CUSTOM_DIFF settings in other categories are NOT silently carried over!
        if (this.autoSyncMode && !Objects.equals(nextVal, ep.rawTarget())) {
            ensureManualModeFromAuto();
        }

        this.restoreArmed = false;
        Map<String, String> overrides = customTargetValues.computeIfAbsent(cat.spec().id(), k -> new LinkedHashMap<>());
        Set<String> set = selectedEntries.computeIfAbsent(cat.spec().id(), k -> new LinkedHashSet<>());
        if (Objects.equals(nextVal, ep.rawCurrent())) {
            overrides.remove(ep.id());
            set.remove(ep.id());
        } else {
            overrides.put(ep.id(), nextVal);
            set.add(ep.id());
        }
        this.statusMessage = "";
        playClick();
        refreshButtons();
    }

    private void openKeyBindsChild() {
        if (this.minecraft == null) return;
        this.openingChildScreen = true;
        this.returningFromChild = true;
        this.minecraft.setScreen(new KeyBindsScreen(this, this.minecraft.options));
        this.openingChildScreen = false;
    }

    private void refreshButtons() {
        int totalSel = countTotalSelected();
        int customSel = countSelectedCustomOverrides();
        boolean modePrefChanged = (this.autoSyncMode != plan.state().autoApplyPackDefaults());

        if (applyButton != null) {
            applyButton.active = totalSel > 0 || modePrefChanged;
            String label;
            if (autoSyncMode) {
                label = totalSel > 0
                        ? "Apply Pack Defaults (" + totalSel + ")"
                        : (modePrefChanged ? "Enable Auto-Sync" : "Pack Defaults Active");
            } else {
                label = totalSel > 0
                        ? "Apply Selected (" + totalSel + ")"
                        : (modePrefChanged ? "Save Manual Mode" : (appliedInSession ? "Up to Date" : "Nothing Selected"));
            }
            applyButton.setMessage(Component.literal(label));
            applyButton.setTooltip(Tooltip.create(Component.literal(autoSyncMode
                    ? "Creates a timestamped backup, applies ALL ReForging pack defaults live, verifies disk, and enables automatic sync for future pack updates."
                    : "Creates a timestamped backup, applies only your selected changes live in memory & on disk, and keeps manual review mode for future updates.")));
        }

        if (restoreButton != null) {
            boolean hasBackup = !backups.isEmpty();
            restoreButton.active = hasBackup;
            if (!hasBackup) {
                restoreButton.setMessage(Component.literal("No Backup"));
                restoreButton.setTooltip(Tooltip.create(Component.literal(
                        "Backups are saved automatically in config/reforging-defaults-backups/ whenever settings are applied.")));
            } else {
                DefaultsSyncEngine.BackupInfo latest = backups.get(0);
                boolean isUndo = latest.isPreRestore();
                String lbl = restoreArmed
                        ? (isUndo ? "Confirm Undo" : "Confirm Restore")
                        : (isUndo ? "Undo Restore" : "Restore Backup");
                restoreButton.setMessage(Component.literal(lbl));
                restoreButton.setTooltip(Tooltip.create(Component.literal(
                        (isUndo ? "Latest pre-restore snapshot: " : "Latest apply backup: ") + latest.name()
                                + "\nFiles: " + String.join(", ", latest.relativeFiles())
                                + "\n\nClick once to arm, click again to restore & reload live.")));
            }
        }

        DefaultsSyncEngine.CategoryPlan active = activeCategory();
        if (catSafeButton != null && active != null) {
            catSafeButton.active = countCategorySafeInScope(active) > 0;
        }
        if (catCustomButton != null && active != null) {
            catCustomButton.active = countCategoryVisibleActionable(active) > 0;
        }
        if (catClearButton != null && active != null) {
            catClearButton.active = !selectedEntries.getOrDefault(active.spec().id(), Set.of()).isEmpty();
        }

        if (statusMessage.isEmpty()) {
            if (autoSyncMode) {
                if (totalSel > 0) {
                    statusMessage = "Recommended: Applies all " + totalSel + " pack defaults & auto-syncs future updates (backup saved first)";
                    statusColor = COL_GREEN;
                } else {
                    statusMessage = "Auto-Sync active: All settings match ReForging " + plan.manifest().packVersion() + " defaults";
                    statusColor = COL_GREEN;
                }
            } else if (totalSel > 0) {
                statusMessage = "Custom: " + totalSel + " change" + (totalSel == 1 ? "" : "s") + " selected"
                        + (customSel > 0 ? " (incl. " + customSel + " custom override" + (customSel == 1 ? "" : "s") + ")" : " · personal binds protected")
                        + " · Backup saved automatically";
                statusColor = customSel > 0 ? COL_AMBER : COL_TEXT_SUB;
            } else if (modePrefChanged) {
                statusMessage = "Click 'Save Manual Mode' to disable automatic pack sync on future updates.";
                statusColor = COL_ACCENT_CYAN;
            } else if (plan.totalApplicableChanges() == 0 && plan.totalCustomDiffs() == 0) {
                statusMessage = "All mod configs match ReForging " + plan.manifest().packVersion() + " defaults.";
                statusColor = COL_GREEN;
            } else {
                statusMessage = "Select individual settings above, click 'Value' to customize mod configs, or switch to Pack Defaults.";
                statusColor = COL_TEXT_SUB;
            }
        }
    }

    private int countTotalSelected() {
        int total = 0;
        for (DefaultsSyncEngine.CategoryPlan cp : plan.categories()) {
            Set<String> set = selectedEntries.getOrDefault(cp.spec().id(), Set.of());
            Map<String, String> overrides = customTargetValues.getOrDefault(cp.spec().id(), Map.of());
            for (DefaultsSyncEngine.EntryPlan ep : cp.entries()) {
                if (!set.contains(ep.id())) continue;
                boolean hasOverride = overrides.containsKey(ep.id())
                        && !Objects.equals(overrides.get(ep.id()), ep.rawCurrent());
                if (ep.isActionable() || hasOverride) {
                    total++;
                }
            }
        }
        return total;
    }

    private int countSelectedCustomOverrides() {
        int total = 0;
        for (DefaultsSyncEngine.CategoryPlan cp : plan.categories()) {
            Set<String> set = selectedEntries.getOrDefault(cp.spec().id(), Set.of());
            for (DefaultsSyncEngine.EntryPlan ep : cp.entries()) {
                if (ep.status() == DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF && set.contains(ep.id())) {
                    total++;
                }
            }
        }
        return total;
    }

    private void onApply() {
        this.restoreArmed = false;
        int totalSel = countTotalSelected();

        if (totalSel == 0) {
            try {
                DefaultsSyncEngine.saveState(
                        gameDir,
                        plan.manifest().revision(),
                        autoSyncMode ? "enabled_auto_sync" : "switched_to_manual",
                        autoSyncMode
                );
                DefaultsSyncEngine.SyncPlan refreshed = DefaultsSyncClient.buildLivePlan(gameDir);
                if (refreshed != null) {
                    this.plan = refreshed;
                }
                this.appliedInSession = true;
                this.statusMessage = autoSyncMode
                        ? "Auto-Sync enabled: Future pack updates will apply all ReForging defaults automatically."
                        : "Manual mode saved: Future pack updates will ask once before changing settings.";
                this.statusColor = COL_GREEN;
                rebuildWidgets();
            } catch (Exception e) {
                this.statusMessage = "Error saving mode: " + e.getMessage();
                this.statusColor = COL_CORAL;
                refreshButtons();
            }
            return;
        }

        DefaultsSyncEngine.ApplyResult result = autoSyncMode
                ? DefaultsSyncEngine.applyAllPackDefaults(gameDir, plan, false)
                : DefaultsSyncEngine.applySelectedEntries(
                        gameDir, plan, selectedEntries, customTargetValues, Boolean.FALSE, false);

        if (!result.errors().isEmpty()) {
            // If some targets succeeded on disk before a partial error, sync ONLY those verified successes live
            // so memory and disk never diverge.
            if (result.changedAnything()) {
                DefaultsSyncClient.applyLiveChanges(gameDir, result);
                this.backups = DefaultsSyncEngine.listBackups(gameDir);
                DefaultsSyncEngine.SyncPlan partialPlan = DefaultsSyncClient.buildLivePlan(gameDir);
                if (partialPlan != null) {
                    this.plan = partialPlan;
                    pruneStaleSelectionsAfterRefresh();
                }
            }
            this.statusMessage = (result.changedAnything()
                    ? "Partial error (" + result.appliedChanges() + " applied): "
                    : "Error: ") + String.join("; ", result.errors());
            this.statusColor = COL_CORAL;
            rebuildWidgets();
            return;
        }
        DefaultsSyncClient.LiveSyncReport live = DefaultsSyncClient.applyLiveChanges(gameDir, result);
        boolean hasWarn = !result.warnings().isEmpty() || !live.liveWarnings().isEmpty();
        String stateSaveError = null;
        if (!hasWarn) {
            try {
                String actionTag = autoSyncMode
                        ? "auto_applied_pack_defaults"
                        : (result.customOverridesApplied() > 0 ? "applied_with_overrides" : "applied");
                DefaultsSyncEngine.saveState(gameDir, plan.manifest().revision(), actionTag, autoSyncMode);
            } catch (Exception e) {
                stateSaveError = e.getMessage();
            }
        }
        this.appliedInSession = !hasWarn && stateSaveError == null;
        this.backups = DefaultsSyncEngine.listBackups(gameDir);
        this.customTargetValues.clear();

        DefaultsSyncEngine.SyncPlan refreshed = DefaultsSyncClient.buildLivePlan(gameDir);
        if (refreshed != null) {
            this.plan = refreshed;
            applySelectionForCurrentMode();
        }

        String reloadedStr = live.reloadedSubsystems().isEmpty()
                ? "disk verified"
                : "live: " + String.join(", ", live.reloadedSubsystems());
        String backupName = result.backupDir() != null ? result.backupDir().getFileName().toString() : "none";
        if (stateSaveError != null) {
            this.statusMessage = "Applied " + result.appliedChanges() + " settings, but state save failed: " + stateSaveError;
            this.statusColor = COL_CORAL;
        } else if (hasWarn) {
            List<String> allWarns = new ArrayList<>();
            allWarns.addAll(result.warnings());
            allWarns.addAll(live.liveWarnings());
            this.statusMessage = "! Applied " + result.appliedChanges() + " (" + reloadedStr
                    + "), live warning: " + String.join("; ", allWarns);
            this.statusColor = COL_AMBER;
        } else {
            this.statusMessage = "Applied " + result.appliedChanges()
                    + " setting" + (result.appliedChanges() == 1 ? "" : "s")
                    + (autoSyncMode ? " · Auto-Sync ON" : "")
                    + " (" + reloadedStr + ") · Backup: " + backupName;
            this.statusColor = COL_GREEN;
        }

        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.sendSystemMessage(
                    Component.literal("[ReForging] " + this.statusMessage)
                            .withStyle(stateSaveError != null ? ChatFormatting.RED
                                    : (hasWarn ? ChatFormatting.YELLOW : ChatFormatting.GREEN)));
        }
        rebuildWidgets();
    }

    private void onRestoreClick() {
        if (backups.isEmpty()) return;
        DefaultsSyncEngine.BackupInfo latest = backups.get(0);
        if (!restoreArmed) {
            restoreArmed = true;
            String actionLabel = latest.isPreRestore() ? "Confirm Undo" : "Confirm Restore";
            statusMessage = "Click '" + actionLabel + "' to restore " + latest.name()
                    + " (" + String.join(", ", latest.relativeFiles()) + ").";
            statusColor = COL_AMBER;
            refreshButtons();
            return;
        }
        restoreArmed = false;
        DefaultsSyncEngine.RestoreResult res = DefaultsSyncEngine.restoreBackup(gameDir, latest.directory());
        if (!res.errors().isEmpty()) {
            if (res.restoredAnything()) {
                DefaultsSyncClient.applyLiveRestore(gameDir, res);
                this.backups = DefaultsSyncEngine.listBackups(gameDir);
            }
            statusMessage = "Restore error: " + String.join("; ", res.errors());
            statusColor = COL_CORAL;
            rebuildWidgets();
            return;
        }
        DefaultsSyncClient.LiveSyncReport live = DefaultsSyncClient.applyLiveRestore(gameDir, res);
        this.backups = DefaultsSyncEngine.listBackups(gameDir);
        this.autoSyncMode = false;
        String stateErr = null;
        try {
            DefaultsSyncEngine.saveState(gameDir, plan.manifest().revision(), "restored_backup", false);
        } catch (Exception e) {
            stateErr = e.getMessage();
        }
        DefaultsSyncEngine.SyncPlan refreshed = DefaultsSyncClient.buildLivePlan(gameDir);
        if (refreshed != null) {
            this.plan = refreshed;
            applySelectionForCurrentMode();
        }
        String reloadedStr = live.reloadedSubsystems().isEmpty()
                ? res.restoredFiles().size() + " files"
                : String.join(", ", live.reloadedSubsystems());
        if (stateErr != null) {
            statusMessage = "Restored " + latest.name() + " (" + reloadedStr + "), but state save failed: " + stateErr;
            statusColor = COL_AMBER;
        } else if (!live.liveWarnings().isEmpty()) {
            statusMessage = "Restored " + latest.name() + " (" + reloadedStr + ") · "
                    + String.join("; ", live.liveWarnings()) + ". Auto-Sync paused.";
            statusColor = COL_AMBER;
        } else {
            statusMessage = "Restored backup " + latest.name() + " live (" + reloadedStr + "). Auto-Sync paused.";
            statusColor = COL_ACCENT_CYAN;
        }
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.sendSystemMessage(
                    Component.literal("[ReForging] " + statusMessage)
                            .withStyle((stateErr != null || !live.liveWarnings().isEmpty())
                                    ? ChatFormatting.YELLOW : ChatFormatting.AQUA));
        }
        rebuildWidgets();
    }

    private void onKeepOrClose() {
        if (startupPrompt && !appliedInSession) {
            try {
                DefaultsSyncEngine.markKeptExisting(gameDir, plan.manifest().revision());
            } catch (Exception e) {
                if (!closeErrorWarnedOnce) {
                    closeErrorWarnedOnce = true;
                    statusMessage = "Could not save review state (" + e.getMessage() + "). Click again to close anyway.";
                    statusColor = COL_CORAL;
                    refreshButtons();
                    return;
                }
            }
        }
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void onClose() {
        if (openingChildScreen) {
            return;
        }
        // Guarantee once-per-revision behavior even if the player dismisses the startup screen with Esc.
        onKeepOrClose();
    }

    private int maxCatScroll() {
        int contentH = plan.categories().size() * CAT_ROW_H;
        return Math.max(0, contentH - (leftH - 18));
    }

    private int maxEntryScroll() {
        int contentH = visibleEntries(activeCategory()).size() * ENTRY_ROW_H;
        return Math.max(0, contentH - entryListH);
    }

    private void clampScrolls() {
        catScroll = Math.max(0.0, Math.min(catScroll, maxCatScroll()));
        entryScroll = Math.max(0.0, Math.min(entryScroll, maxEntryScroll()));
    }

    private void playClick() {
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= leftX && mouseX <= leftX + leftW && mouseY >= leftY + 16 && mouseY <= leftY + leftH) {
            catScroll -= scrollY * SCROLL_STEP;
            clampScrolls();
            return true;
        }
        if (mouseX >= rightX && mouseX <= rightX + rightW && mouseY >= entryListY && mouseY <= entryListY + entryListH) {
            entryScroll -= scrollY * SCROLL_STEP;
            clampScrolls();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() != 0) {
            return false;
        }
        double mx = event.x();
        double my = event.y();

        // 1. Top 2-Mode Selector Bar click
        if (my >= modeY && my <= modeY + modeH) {
            if (mx >= modeAutoX && mx <= modeAutoX + modeAutoW) {
                switchToAutoMode();
                return true;
            }
            if (mx >= modeCustomX && mx <= modeCustomX + modeCustomW) {
                switchToCustomMode(true);
                return true;
            }
        }

        // 2. Left Mods/Categories pane click
        int catViewportTop = leftY + 16;
        int catViewportBottom = leftY + leftH - 2;
        if (mx >= leftX && mx <= leftX + leftW - 6 && my >= catViewportTop && my <= catViewportBottom) {
            int relY = (int) (my - catViewportTop + catScroll);
            int idx = relY / CAT_ROW_H;
            if (idx >= 0 && idx < plan.categories().size()) {
                DefaultsSyncEngine.CategoryPlan cat = plan.categories().get(idx);
                if (mx <= leftX + 24 && countCategoryVisibleActionable(cat) > 0) {
                    toggleCategoryQuick(cat);
                } else {
                    selectedCategoryIdx = idx;
                    entryScroll = 0.0;
                    restoreArmed = false;
                    rebuildWidgets();
                }
                playClick();
                return true;
            }
        }

        // 3. Right detail entries pane click (checkbox OR value cycler chip)
        DefaultsSyncEngine.CategoryPlan active = activeCategory();
        if (active != null && mx >= rightX + 4 && mx <= rightX + rightW - 8
                && my >= entryListY && my <= entryListY + entryListH) {
            List<DefaultsSyncEngine.EntryPlan> entries = visibleEntries(active);
            int relY = (int) (my - entryListY + entryScroll);
            int idx = relY / ENTRY_ROW_H;
            if (idx >= 0 && idx < entries.size()) {
                DefaultsSyncEngine.EntryPlan ep = entries.get(idx);
                int rowRight = rightX + rightW - (maxEntryScroll() > 0 ? 8 : 4);

                // Check click on in-game value cycler button for multi-choice settings (Xaero / EMI)
                if (ep.allowedValues() != null && ep.allowedValues().size() >= 2) {
                    int chipW = computeValueChipWidth(active, ep);
                    int chipX = rowRight - chipW - 4;
                    if (mx >= chipX && mx <= chipX + chipW) {
                        cycleEntryAllowedValue(active, ep);
                        return true;
                    }
                }

                if (ep.isActionable() || customTargetValues.getOrDefault(active.spec().id(), Map.of()).containsKey(ep.id())) {
                    boolean wasChecked = selectedEntries.getOrDefault(active.spec().id(), Set.of()).contains(ep.id());
                    ensureManualModeFromAuto();
                    this.restoreArmed = false;
                    Set<String> set = selectedEntries.computeIfAbsent(active.spec().id(), k -> new LinkedHashSet<>());
                    if (wasChecked) {
                        set.remove(ep.id());
                        customTargetValues.getOrDefault(active.spec().id(), Map.of()).remove(ep.id());
                    } else {
                        set.add(ep.id());
                    }
                    this.statusMessage = "";
                    playClick();
                    refreshButtons();
                    return true;
                }
            }
        }
        return false;
    }

    private String effectiveDisplayValue(DefaultsSyncEngine.CategoryPlan cat, DefaultsSyncEngine.EntryPlan ep) {
        Map<String, String> overrides = customTargetValues.getOrDefault(cat.spec().id(), Map.of());
        String raw = overrides.getOrDefault(ep.id(),
                selectedEntries.getOrDefault(cat.spec().id(), Set.of()).contains(ep.id())
                        ? ep.rawTarget()
                        : (ep.rawCurrent() != null ? ep.rawCurrent() : ep.rawTarget()));
        return DefaultsSyncEngine.formatCfgValueDisplay(ep.rawKey(), raw);
    }

    private int computeValueChipWidth(DefaultsSyncEngine.CategoryPlan cat, DefaultsSyncEngine.EntryPlan ep) {
        String txt = "Value: " + effectiveDisplayValue(cat, ep) + " v";
        return Math.min(138, this.font.width(txt) + 10);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Note: Screen.extractBackground() already runs panorama + single-pass blur before extractRenderState().
        // Main panel & border
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, COL_BG);
        graphics.outline(panelX, panelY, panelW, panelH, COL_BORDER);

        // Header strip
        graphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + 32, COL_HEADER);
        graphics.fill(panelX + 1, panelY + 32, panelX + panelW - 1, panelY + 33, COL_BORDER);

        String titleText = "ReForging Pack Settings";
        String verTag = " (" + plan.manifest().packVersion() + " · Rev " + plan.manifest().revision() + ")";
        graphics.text(this.font, titleText, panelX + 10, panelY + 6, COL_TEXT_MAIN);
        graphics.text(this.font, verTag, panelX + 10 + this.font.width(titleText), panelY + 6, COL_ACCENT_CYAN);

        int newDiffs = plan.newDiffsSince(initialReviewedRevision);
        int allApplicable = plan.totalApplicableChanges();
        int allCustom = plan.totalCustomDiffs();
        String subText;
        if (onlyNewFilter && initialReviewedRevision > 0) {
            subText = newDiffs + " new change" + (newDiffs == 1 ? "" : "s") + " since your last review"
                    + " · Shown once per update";
        } else if (allApplicable > 0 || allCustom > 0) {
            subText = allApplicable + " pack update" + (allApplicable == 1 ? "" : "s")
                    + (allCustom > 0 ? " · " + allCustom + " personal setting" + (allCustom == 1 ? "" : "s") : "");
        } else {
            subText = plan.state().autoApplyPackDefaults()
                    ? "Auto-Sync active · All mod configs match ReForging " + plan.manifest().packVersion()
                    : "All mod configs match ReForging " + plan.manifest().packVersion();
        }
        int subMaxW = (scopeButton != null ? scopeButton.getX() : panelX + panelW - 180) - (panelX + 14);
        graphics.text(this.font, trimToWidth(subText, Math.max(80, subMaxW)), panelX + 10, panelY + 19, COL_TEXT_SUB);

        // Top 2-Mode Selector Bar
        renderModeSelectorBar(graphics, mouseX, mouseY);

        // Left & right pane containers
        graphics.fill(leftX, leftY, leftX + leftW, leftY + leftH, COL_PANE);
        graphics.outline(leftX, leftY, leftW, leftH, COL_BORDER_SUBTLE);
        graphics.fill(leftX + 1, leftY + 1, leftX + leftW - 1, leftY + 15, 0xFF192332);
        graphics.text(this.font, "MODS (" + plan.categories().size() + ")", leftX + 6, leftY + 4, COL_TEXT_MUTED);

        graphics.fill(rightX, rightY, rightX + rightW, rightY + rightH, COL_PANE);
        graphics.outline(rightX, rightY, rightW, rightH, COL_BORDER_SUBTLE);

        renderCategoriesPane(graphics, mouseX, mouseY);
        renderDetailsPane(graphics, mouseX, mouseY);

        // Footer status banner
        int statusY = panelY + panelH - 38;
        graphics.fill(panelX + 8, statusY - 2, panelX + panelW - 8, statusY + 10, 0x88151E2B);
        String fittedStatus = trimToWidth(statusMessage, panelW - 24);
        graphics.centeredText(this.font, fittedStatus, panelX + panelW / 2, statusY, statusColor);

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void renderModeSelectorBar(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        // Left card: Always Use Pack Settings (Recommended)
        boolean hoverAuto = mouseX >= modeAutoX && mouseX <= modeAutoX + modeAutoW
                && mouseY >= modeY && mouseY <= modeY + modeH;
        int autoBg = autoSyncMode ? 0xDD152E28 : (hoverAuto ? 0xCC1B2838 : 0xAA141B26);
        int autoBorder = autoSyncMode ? COL_GREEN : (hoverAuto ? COL_BORDER : COL_BORDER_SUBTLE);
        graphics.fill(modeAutoX, modeY, modeAutoX + modeAutoW, modeY + modeH, autoBg);
        graphics.outline(modeAutoX, modeY, modeAutoW, modeH, autoBorder);
        drawRadio(graphics, modeAutoX + 7, modeY + 9, autoSyncMode, COL_GREEN);

        String autoHead = "Always Use Pack Settings";
        String recBadge = " RECOMMENDED";
        int tx = modeAutoX + 21;
        graphics.text(this.font, trimToWidth(autoHead, modeAutoW - 108), tx, modeY + 4,
                autoSyncMode ? 0xFFFFFFFF : COL_TEXT_MAIN);
        int bx = tx + this.font.width(autoHead) + 4;
        int bw = this.font.width(recBadge) + 4;
        if (bx + bw < modeAutoX + modeAutoW - 4) {
            graphics.fill(bx, modeY + 3, bx + bw, modeY + 13, 0x88184B32);
            graphics.outline(bx, modeY + 3, bw, 10, 0xAA4BD187);
            graphics.text(this.font, recBadge.trim(), bx + 3, modeY + 4, COL_GREEN);
        }
        if (modeH >= 26) {
            String autoSub = "Auto-applies all pack defaults now & on every future update";
            graphics.text(this.font, trimToWidth(autoSub, modeAutoW - 25), tx, modeY + 16,
                    autoSyncMode ? 0xFFAADCC0 : COL_TEXT_MUTED);
        }

        // Right card: Custom Selection
        boolean hoverCustom = mouseX >= modeCustomX && mouseX <= modeCustomX + modeCustomW
                && mouseY >= modeY && mouseY <= modeY + modeH;
        int customBg = !autoSyncMode ? 0xDD17273B : (hoverCustom ? 0xCC1B2838 : 0xAA141B26);
        int customBorder = !autoSyncMode ? COL_ACCENT_CYAN : (hoverCustom ? COL_BORDER : COL_BORDER_SUBTLE);
        graphics.fill(modeCustomX, modeY, modeCustomX + modeCustomW, modeY + modeH, customBg);
        graphics.outline(modeCustomX, modeY, modeCustomW, modeH, customBorder);
        drawRadio(graphics, modeCustomX + 7, modeY + 9, !autoSyncMode, COL_ACCENT_CYAN);

        int cx = modeCustomX + 21;
        graphics.text(this.font, trimToWidth("Custom Selection", modeCustomW - 26), cx, modeY + 4,
                !autoSyncMode ? 0xFFFFFFFF : COL_TEXT_MAIN);
        if (modeH >= 26) {
            String customSub = "Pick per-mod configs & keep personal binds";
            graphics.text(this.font, trimToWidth(customSub, modeCustomW - 25), cx, modeY + 16,
                    !autoSyncMode ? 0xFFAAD7EA : COL_TEXT_MUTED);
        }
    }

    private void drawRadio(GuiGraphicsExtractor graphics, int x, int y, boolean selected, int activeColor) {
        graphics.fill(x, y, x + 9, y + 9, 0xFF0E141E);
        graphics.outline(x, y, 9, 9, selected ? activeColor : 0xFF56687E);
        if (selected) {
            graphics.fill(x + 2, y + 2, x + 7, y + 7, activeColor);
        }
    }

    private void renderCategoriesPane(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int vpTop = leftY + 16;
        int vpBottom = leftY + leftH - 2;
        int vpH = vpBottom - vpTop;
        int maxScroll = maxCatScroll();
        int cardRight = leftX + leftW - (maxScroll > 0 ? 7 : 2);

        graphics.enableScissor(leftX + 1, vpTop, leftX + leftW - 1, vpBottom);
        List<DefaultsSyncEngine.CategoryPlan> cats = plan.categories();
        for (int i = 0; i < cats.size(); i++) {
            DefaultsSyncEngine.CategoryPlan cat = cats.get(i);
            int y = vpTop + i * CAT_ROW_H - (int) catScroll;
            if (y + CAT_ROW_H < vpTop || y > vpBottom) {
                continue;
            }
            boolean isActive = (i == selectedCategoryIdx);
            boolean hovered = mouseX >= leftX + 2 && mouseX <= cardRight
                    && mouseY >= Math.max(vpTop, y) && mouseY < Math.min(vpBottom, y + CAT_ROW_H - 2);
            int bg = isActive ? COL_ROW_ACTIVE : (hovered ? COL_ROW_HOVER : (i % 2 == 0 ? COL_ROW_EVEN : COL_ROW_ODD));
            graphics.fill(leftX + 2, y + 1, cardRight, y + CAT_ROW_H - 2, bg);
            if (isActive) {
                graphics.fill(leftX + 2, y + 1, leftX + 5, y + CAT_ROW_H - 2, COL_ACCENT_CYAN);
            }

            Set<String> chosen = selectedEntries.getOrDefault(cat.spec().id(), Set.of());
            int safeInScope = countCategorySafeInScope(cat);
            int customInScope = countCategoryCustomInScope(cat);
            int actionableTotal = safeInScope + customInScope;
            int chosenCount = 0;
            for (DefaultsSyncEngine.EntryPlan ep : cat.entries()) {
                boolean hasOv = customTargetValues.getOrDefault(cat.spec().id(), Map.of()).containsKey(ep.id());
                if ((ep.isActionable() && matchesScope(ep) || hasOv) && chosen.contains(ep.id())) {
                    chosenCount++;
                }
            }
            int cbState = chosenCount == 0 ? 0 : (actionableTotal > 0 && chosenCount >= actionableTotal ? 2 : 1);
            drawCheckbox(graphics, leftX + 8, y + 7, cbState, actionableTotal > 0 || chosenCount > 0, false);

            // Pure Mod / System Name on Line 1
            int textX = leftX + 24;
            int maxTitleW = cardRight - textX - 4;
            String title = trimToWidth(cat.spec().label(), maxTitleW);
            int titleColor = isActive ? 0xFFFFFFFF : (actionableTotal > 0 || chosenCount > 0 ? COL_TEXT_MAIN : COL_TEXT_MUTED);
            graphics.text(this.font, title, textX, y + 5, titleColor);

            // Clean count badges on Line 2
            int bx = textX;
            int by = y + 19;
            if (safeInScope > 0) {
                String up = "+" + safeInScope + (onlyNewFilter ? " new" : (safeInScope == 1 ? " update" : " updates"));
                graphics.text(this.font, up, bx, by, COL_GREEN);
                bx += this.font.width(up) + 5;
            }
            if (customInScope > 0) {
                String cu = customInScope + " custom";
                graphics.text(this.font, cu, bx, by, COL_AMBER);
                bx += this.font.width(cu) + 5;
            }
            if (actionableTotal == 0 && chosenCount == 0) {
                graphics.text(this.font, onlyNewFilter ? "No new changes" : "Up to date", bx, by, COL_TEXT_MUTED);
            } else if (chosenCount > 0) {
                String selTag = "(" + chosenCount + " sel)";
                if (bx + this.font.width(selTag) < cardRight - 2) {
                    graphics.text(this.font, selTag, bx, by, COL_ACCENT_CYAN);
                }
            }
        }
        graphics.disableScissor();

        if (maxScroll > 0) {
            drawScrollbar(graphics, leftX + leftW - 5, vpTop + 1, vpH - 2, catScroll, maxScroll, cats.size() * CAT_ROW_H);
        }
    }

    private void renderDetailsPane(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        DefaultsSyncEngine.CategoryPlan active = activeCategory();
        if (active == null) {
            graphics.centeredText(this.font, "No mod settings categories found.", rightX + rightW / 2, rightY + 40, COL_TEXT_MUTED);
            return;
        }

        // Detailed heading & wrapped description
        int dx = rightX + 8;
        int dy = rightY + 5;
        String heading = trimToWidth(active.spec().detailTitle(), rightW - 16);
        graphics.text(this.font, heading, dx, dy, COL_ACCENT_CYAN);

        List<FormattedCharSequence> descLines = this.font.split(
                Component.literal(active.spec().description()), Math.max(80, rightW - 16));
        int shownDesc = Math.min(maxDescLines(), descLines.size());
        for (int i = 0; i < shownDesc; i++) {
            graphics.text(this.font, descLines.get(i), dx, dy + 12 + i * 10, COL_TEXT_SUB);
        }

        graphics.fill(rightX + 4, entryListY - 2, rightX + rightW - 4, entryListY - 1, COL_BORDER_SUBTLE);

        List<DefaultsSyncEngine.EntryPlan> entries = visibleEntries(active);
        int vpTop = entryListY;
        int vpBottom = entryListY + entryListH;
        if (entries.isEmpty()) {
            graphics.centeredText(this.font,
                    onlyNewFilter
                            ? "No new changes for " + active.spec().label() + " in " + plan.manifest().packVersion() + "."
                            : "All " + active.spec().label() + " settings match ReForging defaults.",
                    rightX + rightW / 2, vpTop + 26, COL_GREEN);
            graphics.centeredText(this.font,
                    onlyNewFilter
                            ? "Click 'New in " + plan.manifest().packVersion() + "' above to view or customize all settings."
                            : "Click 'Show Unchanged' above to inspect or customize settings already at pack defaults.",
                    rightX + rightW / 2, vpTop + 40, COL_TEXT_MUTED);
            return;
        }

        int maxScroll = maxEntryScroll();
        int rowRight = rightX + rightW - (maxScroll > 0 ? 8 : 4);
        Set<String> chosen = selectedEntries.getOrDefault(active.spec().id(), Set.of());
        Map<String, String> overrides = customTargetValues.getOrDefault(active.spec().id(), Map.of());

        graphics.enableScissor(rightX + 1, vpTop, rightX + rightW - 1, vpBottom);
        for (int i = 0; i < entries.size(); i++) {
            DefaultsSyncEngine.EntryPlan ep = entries.get(i);
            int y = vpTop + i * ENTRY_ROW_H - (int) entryScroll;
            if (y + ENTRY_ROW_H < vpTop || y > vpBottom) {
                continue;
            }
            boolean hasOverride = overrides.containsKey(ep.id())
                    && !Objects.equals(overrides.get(ep.id()), ep.rawCurrent());
            boolean clickable = ep.isActionable() || hasOverride;
            boolean checked = clickable && chosen.contains(ep.id());
            boolean hovered = (clickable || (ep.allowedValues() != null && ep.allowedValues().size() >= 2))
                    && mouseX >= rightX + 4 && mouseX <= rowRight
                    && mouseY >= Math.max(vpTop, y) && mouseY < Math.min(vpBottom, y + ENTRY_ROW_H - 2);

            int bg = hovered ? COL_ROW_HOVER : (checked
                    ? (ep.status() == DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF ? 0xBB2C2418 : 0xBB162825)
                    : (i % 2 == 0 ? COL_ROW_EVEN : COL_ROW_ODD));
            graphics.fill(rightX + 4, y + 1, rowRight, y + ENTRY_ROW_H - 2, bg);

            boolean isCustomOverride = ep.status() == DefaultsSyncEngine.EntryStatus.CUSTOM_DIFF;
            drawCheckbox(graphics, rightX + 9, y + 8, checked ? 2 : 0, clickable, isCustomOverride);

            // Right-aligned status pill
            String pillText;
            int pillColor;
            int pillBg;
            int pillBorder;
            if (hasOverride && !Objects.equals(overrides.get(ep.id()), ep.rawTarget())) {
                pillText = "CUSTOM SET";
                pillColor = COL_ACCENT_CYAN;
                pillBg = 0x77143A4A;
                pillBorder = 0xAA47C5E8;
            } else {
                switch (ep.status()) {
                    case SAFE_UPDATE -> {
                        if (ep.optional() && !checked) {
                            pillText = "OPTIONAL";
                            pillColor = COL_BLUE;
                            pillBg = 0x661B3152;
                            pillBorder = 0x995B93E0;
                        } else if (ep.isNewSince(initialReviewedRevision) && initialReviewedRevision > 0) {
                            pillText = "NEW";
                            pillColor = COL_GREEN;
                            pillBg = 0x88164A30;
                            pillBorder = 0xCC4EE092;
                        } else {
                            pillText = "UPDATE";
                            pillColor = COL_GREEN;
                            pillBg = 0x77163F29;
                            pillBorder = 0xAA3A9B66;
                        }
                    }
                    case CUSTOM_DIFF -> {
                        pillText = checked ? "OVERRIDE" : "CUSTOM";
                        pillColor = COL_AMBER;
                        pillBg = checked ? 0xAA593D10 : 0x77402E11;
                        pillBorder = checked ? 0xCCF2B94B : 0x99B88934;
                    }
                    case OBSOLETE_REMOVE -> {
                        pillText = "REMOVE";
                        pillColor = COL_CORAL;
                        pillBg = 0x774C1D1D;
                        pillBorder = 0xAAAD4949;
                    }
                    default -> {
                        pillText = "DEFAULT";
                        pillColor = COL_TEXT_MUTED;
                        pillBg = 0x551F2A3A;
                        pillBorder = 0x8835465E;
                    }
                }
            }
            int pillW = this.font.width(pillText) + 8;
            int pillX = rowRight - pillW - 4;
            graphics.fill(pillX, y + 3, pillX + pillW, y + 14, pillBg);
            graphics.outline(pillX, y + 3, pillW, 11, pillBorder);
            graphics.text(this.font, pillText, pillX + 4, y + 5, pillColor);

            // Line 1: Entry label
            int textX = rightX + 25;
            int labelMaxW = Math.max(40, pillX - textX - 6);
            String label = trimToWidth(ep.label(), labelMaxW);
            int labelColor = clickable || (ep.allowedValues() != null && ep.allowedValues().size() >= 2)
                    ? COL_TEXT_MAIN : COL_TEXT_MUTED;
            graphics.text(this.font, label, textX, y + 4, labelColor);

            // Optional right-aligned clickable value cycler chip on Line 2 for multi-choice settings
            int diffRightBound = rowRight - 6;
            if (ep.allowedValues() != null && ep.allowedValues().size() >= 2) {
                String valTxt = "Value: " + effectiveDisplayValue(active, ep) + " v";
                int chipW = computeValueChipWidth(active, ep);
                int chipX = rowRight - chipW - 4;
                boolean chipHover = mouseX >= chipX && mouseX <= chipX + chipW
                        && mouseY >= Math.max(vpTop, y + 14) && mouseY <= Math.min(vpBottom, y + 27);
                graphics.fill(chipX, y + 15, chipX + chipW, y + 27, chipHover ? 0xEE233C57 : 0xCC192A3D);
                graphics.outline(chipX, y + 15, chipW, 12, chipHover ? COL_ACCENT_CYAN : COL_BORDER);
                graphics.text(this.font, trimToWidth(valTxt, chipW - 6), chipX + 4, y + 17, COL_ACCENT_CYAN);
                diffRightBound = chipX - 6;
            }

            // Line 2: Clean Current -> Target diff
            int diffY = y + 17;
            int availDiffW = Math.max(40, diffRightBound - textX);
            String shownTarget = hasOverride
                    ? DefaultsSyncEngine.formatCfgValueDisplay(ep.rawKey(), overrides.get(ep.id()))
                    : ep.targetDisplay();

            if (!clickable) {
                String synced = trimToWidth("Current: " + ep.currentDisplay() + " (pack default)", availDiffW);
                graphics.text(this.font, synced, textX, diffY, COL_TEXT_MUTED);
            } else {
                String curPrefix = isCustomOverride ? "Yours: " : "";
                String curStr = curPrefix + ep.currentDisplay();
                String arrow = "  ->  ";
                String tgtPrefix = isCustomOverride ? "Pack: " : "";
                String tgtStr = tgtPrefix + shownTarget;

                if (this.font.width(curStr + arrow + tgtStr) <= availDiffW) {
                    int cx = textX;
                    graphics.text(this.font, curStr, cx, diffY, isCustomOverride ? COL_AMBER : COL_TEXT_SUB);
                    cx += this.font.width(curStr);
                    graphics.text(this.font, arrow, cx, diffY, COL_TEXT_MUTED);
                    cx += this.font.width(arrow);
                    int targetCol = hasOverride ? COL_ACCENT_CYAN
                            : (ep.status() == DefaultsSyncEngine.EntryStatus.OBSOLETE_REMOVE ? COL_CORAL : COL_GREEN);
                    graphics.text(this.font, tgtStr, cx, diffY, targetCol);
                } else {
                    String compact = trimToWidth(curStr + " -> " + tgtStr, availDiffW);
                    graphics.text(this.font, compact, textX, diffY, isCustomOverride ? COL_AMBER : COL_GREEN);
                }
            }
        }
        graphics.disableScissor();

        if (maxScroll > 0) {
            drawScrollbar(graphics, rightX + rightW - 5, vpTop + 1, vpBottom - vpTop - 2,
                    entryScroll, maxScroll, entries.size() * ENTRY_ROW_H);
        }
    }

    private void drawCheckbox(
            GuiGraphicsExtractor graphics,
            int x,
            int y,
            int state,
            boolean enabled,
            boolean amberAccent
    ) {
        int size = 11;
        int border = !enabled ? 0xFF334154
                : (state > 0 ? (amberAccent ? COL_AMBER : COL_GREEN) : 0xFF56687E);
        int fill = !enabled ? 0x66121822 : (state > 0 ? (amberAccent ? 0xAA3B2B10 : 0xAA163829) : 0xAA0E141E);
        graphics.fill(x, y, x + size, y + size, fill);
        graphics.outline(x, y, size, size, border);
        if (state == 2) {
            int mark = amberAccent ? COL_AMBER : COL_GREEN;
            graphics.fill(x + 3, y + 3, x + size - 3, y + size - 3, mark);
        } else if (state == 1) {
            graphics.fill(x + 2, y + 5, x + size - 2, y + 7, COL_ACCENT_CYAN);
        }
    }

    private void drawScrollbar(
            GuiGraphicsExtractor graphics,
            int x,
            int y,
            int trackH,
            double scroll,
            int maxScroll,
            int contentH
    ) {
        if (trackH <= 8 || maxScroll <= 0 || contentH <= 0) return;
        graphics.fill(x, y, x + 3, y + trackH, 0x66202C3D);
        int thumbH = Math.max(16, Math.min(trackH, trackH * trackH / contentH));
        int thumbY = y + (int) ((trackH - thumbH) * (scroll / maxScroll));
        graphics.fill(x, thumbY, x + 3, thumbY + thumbH, COL_ACCENT_CYAN);
    }

    private String trimToWidth(String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 8 || this.font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int target = Math.max(4, maxWidth - this.font.width(ellipsis));
        return this.font.plainSubstrByWidth(text, target) + ellipsis;
    }
}
