package com.b0btheskull.assistExcavation.client.config.GUI;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge;
import com.b0btheskull.assistExcavation.client.config.ConfigManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Supplier;

@Environment(EnvType.CLIENT)
public class AssistExcavationConfigScreen extends Screen {
    // Tab categories.
    private static final int TAB_MINING = 0;
    private static final int TAB_TOOLS = 1;
    private static final int TAB_SAFETY = 2;
    private static final int TAB_DISPLAY = 3;
    private static final int TAB_PRESETS = 4;
    private static final int TAB_FILTER = 5;
    private static final int TAB_AUTO = 6;
    private static final int TAB_REPAIR = 7;
    private static final int TAB_STRIP = 8;
    private static final int TAB_SURVIVE = 9;
    private static final String[] TAB_KEYS =
            {"mining", "tools", "safety", "display", "presets", "filter", "auto", "repair", "strip", "survive"};

    private final Screen parent;

    // Currently visible tab. Static so it survives reopening the screen within a session.
    private static int category = TAB_MINING;

    // Pending (unsaved) config values — edited in the UI, flushed to Common only on Done.
    private int delayTicks;
    private int reach;
    private int excavationMode;   // 0=rect, 1=sphere, 2=tunnel, 3=vein
    private boolean tunnel3x3;
    private boolean autoToolSwitch;
    private boolean fastInstantBreak;
    private boolean autoBridge;
    private int durabilityThreshold;
    private boolean protectEnchanted;
    private boolean restockTools;
    private boolean restockBlocks;
    private boolean protectBlockEntities;
    private boolean serverSafe;
    private boolean previewOverlay;
    private boolean lavaGuard;
    private int lavaGuardRadius;
    private boolean hudStats;
    private boolean blockFilterEnabled;
    private final LinkedHashSet<String> blockWhitelist = new LinkedHashSet<>();
    private boolean autoClearStopLowHealth;
    private int autoClearHealthThreshold;
    private boolean autoClearStopInventoryFull;
    private boolean autoClearStopNoTargets;
    private int autoClearQuantity;
    private boolean autoClearExplore;
    private EditBox autoClearQuantityBox;
    private boolean regionClearCleanup;

    // Survive tab state.
    private boolean autoEat;
    private int autoEatHunger;
    private boolean runDefense;
    private int runDefenseRadius;

    // Auto-Repair tab state.
    private boolean autoRepairEnabled;
    private int autoRepairThresholdPct;
    private int autoRepairTargetPct;
    private int autoRepairHealthFloor;
    private int autoRepairNoTargetSeconds;
    private boolean autoRepairPreferNonMending;
    private boolean autoRepairAvoidSweep;

    // Strip-mine tab state.
    private int stripCorridorLength;
    private int stripBranchSpacing;
    private int stripBranchLength;
    private int stripTorchInterval;
    private int stripHealthFloor;
    private int stripMobRadius;
    private boolean stripStopInventoryFull;

    // First visible whitelist row on the Filter tab (mouse-wheel scrolled).
    private int filterScroll = 0;
    private static final int MAX_FILTER_ROWS = 5;
    // Search box over the whitelist, and its live text. Rows are drawn from the matching subset,
    // so scrolling only ever has to cover what you actually searched for.
    private EditBox filterSearchBox;
    private String filterSearch = "";
    // Clear-all is a two-click action: the first click arms it, the second empties the list.
    private boolean clearAllArmed = false;

    // Y of the info line, computed in init() per tab.
    private int infoY;

    // Presets-tab state.
    private EditBox presetNameBox;
    private List<String> presetList = List.of();
    private int selectedPreset = 0;

    public AssistExcavationConfigScreen(Screen parent) {
        super(Component.translatable("screen.assist-excavation.config.title"));
        this.parent = parent;
        loadFromCommon();
    }

    /** (Re)load all pending UI values from the live {@link Common} config. */
    private void loadFromCommon() {
        this.delayTicks = Common.getDelayTicks();
        this.reach = Common.getReach();
        this.excavationMode = Common.getExcavationMode();
        this.tunnel3x3 = Common.isTunnel3x3();
        this.autoToolSwitch = Common.isAutoToolSwitch();
        this.fastInstantBreak = Common.isFastInstantBreak();
        this.autoBridge = Common.isAutoBridge();
        this.durabilityThreshold = Common.getDurabilityThreshold();
        this.protectEnchanted = Common.isProtectEnchanted();
        this.restockTools = Common.isRestockTools();
        this.restockBlocks = Common.isRestockBlocks();
        this.protectBlockEntities = Common.isProtectBlockEntities();
        this.serverSafe = Common.isServerSafe();
        this.previewOverlay = Common.isPreviewOverlay();
        this.lavaGuard = Common.isLavaGuard();
        this.lavaGuardRadius = Common.getLavaGuardRadius();
        this.hudStats = Common.isHudStats();
        this.blockFilterEnabled = Common.isBlockFilterEnabled();
        this.blockWhitelist.clear();
        this.blockWhitelist.addAll(Common.getBlockWhitelist());
        this.autoClearStopLowHealth = Common.isAutoClearStopLowHealth();
        this.autoClearHealthThreshold = Common.getAutoClearHealthThreshold();
        this.autoClearStopInventoryFull = Common.isAutoClearStopInventoryFull();
        this.autoClearStopNoTargets = Common.isAutoClearStopNoTargets();
        this.autoClearQuantity = Common.getAutoClearQuantity();
        this.autoClearExplore = Common.isAutoClearExplore();
        this.regionClearCleanup = Common.isRegionClearCleanup();
        this.autoEat = Common.isAutoEat();
        this.autoEatHunger = Common.getAutoEatHunger();
        this.runDefense = Common.isRunDefense();
        this.runDefenseRadius = Common.getRunDefenseRadius();
        this.autoRepairEnabled = Common.isAutoRepairEnabled();
        this.autoRepairThresholdPct = Common.getAutoRepairThresholdPct();
        this.autoRepairTargetPct = Common.getAutoRepairTargetPct();
        this.autoRepairHealthFloor = Common.getAutoRepairHealthFloor();
        this.autoRepairNoTargetSeconds = Common.getAutoRepairNoTargetSeconds();
        this.autoRepairPreferNonMending = Common.isAutoRepairPreferNonMending();
        this.autoRepairAvoidSweep = Common.isAutoRepairAvoidSweep();
        this.stripCorridorLength = Common.getStripCorridorLength();
        this.stripBranchSpacing = Common.getStripBranchSpacing();
        this.stripBranchLength = Common.getStripBranchLength();
        this.stripTorchInterval = Common.getStripTorchInterval();
        this.stripHealthFloor = Common.getStripHealthFloor();
        this.stripMobRadius = Common.getStripMobRadius();
        this.stripStopInventoryFull = Common.isStripStopInventoryFull();
    }

    @Override
    protected void init() {
        super.init();

        final int h = 20;
        final int pitch = 24;
        final int colW = 200;
        int cx = this.width / 2;
        int x = cx - colW / 2;

        // Refresh the preset list each (re)build and keep the selection in range.
        presetList = ConfigManager.presetNames();
        if (selectedPreset >= presetList.size()) {
            selectedPreset = 0;
        }

        // ---- Tab row (wider than the control column so 5 labels fit) ----
        int gap = 4;
        int tabRowW = Math.max(colW, TAB_KEYS.length * 48);
        int tabX0 = cx - tabRowW / 2;
        int catW = (tabRowW - gap * (TAB_KEYS.length - 1)) / TAB_KEYS.length;
        int catY = 28;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            final int idx = i;
            int catX = tabX0 + i * (catW + gap);
            Button tab = Button.builder(
                    Component.translatable("screen.assist-excavation.config.tab." + TAB_KEYS[i]),
                    btn -> {
                        category = idx;
                        clearAllArmed = false; // leaving the tab disarms a half-pressed Clear all
                        rebuildWidgets();
                    }).bounds(catX, catY, catW, h).build();
            tab.active = (i != category); // the active tab is greyed-out (can't click itself)
            addRenderableWidget(tab);
        }

        // ---- Active tab's controls (single centred column) ----
        int y = catY + pitch + 6;
        switch (category) {
            case TAB_MINING -> {
                addRenderableWidget(new DelayTicksSlider(x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.delayTicks", delayTicks),
                        (double) delayTicks / Common.MAX_DELAY_TICKS));
                y += pitch;
                addRenderableWidget(new ReachSlider(x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.reach", reach),
                        (double) (reach - 1) / (Common.MAX_REACH - 1)));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getExcavationModeText,
                        () -> excavationMode = (excavationMode + 1) % (Common.MAX_EXCAVATION_MODE + 1)));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getTunnelSizeText,
                        () -> tunnel3x3 = !tunnel3x3));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getFastBreakText,
                        () -> fastInstantBreak = !fastInstantBreak));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getAutoBridgeText,
                        () -> autoBridge = !autoBridge));
                y += pitch;
            }
            case TAB_TOOLS -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getAutoToolText,
                        () -> autoToolSwitch = !autoToolSwitch));
                y += pitch;
                addRenderableWidget(new DurabilitySlider(x, y, colW, h, getDurabilityText(),
                        (double) durabilityThreshold / Common.MAX_DURABILITY));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getRestockText,
                        () -> restockTools = !restockTools));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getRestockBlocksText,
                        () -> restockBlocks = !restockBlocks));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getProtectEnchantedText,
                        () -> protectEnchanted = !protectEnchanted));
                y += pitch;
            }
            case TAB_SAFETY -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getProtectContainersText,
                        () -> protectBlockEntities = !protectBlockEntities));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getServerSafeText,
                        () -> serverSafe = !serverSafe));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getLavaGuardText,
                        () -> lavaGuard = !lavaGuard));
                y += pitch;
                addRenderableWidget(new LavaRadiusSlider(x, y, colW, h, getLavaRadiusText(),
                        (double) (lavaGuardRadius - Common.MIN_LAVA_GUARD_RADIUS)
                                / (Common.MAX_LAVA_GUARD_RADIUS - Common.MIN_LAVA_GUARD_RADIUS)));
                y += pitch;
            }
            case TAB_DISPLAY -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getPreviewText,
                        () -> previewOverlay = !previewOverlay));
                y += pitch;
                addRenderableWidget(toggle(x, y, colW, h, this::getStatsHudText,
                        () -> hudStats = !hudStats));
                y += pitch;
            }
            case TAB_PRESETS -> {
                // Name field + "save current as preset".
                presetNameBox = new EditBox(this.font, x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.preset.name_hint"));
                presetNameBox.setMaxLength(32);
                presetNameBox.setHint(Component.translatable("screen.assist-excavation.config.preset.name_hint"));
                addRenderableWidget(presetNameBox);
                y += pitch;

                addRenderableWidget(Button.builder(
                        Component.translatable("screen.assist-excavation.config.preset.save"),
                        btn -> savePreset()).bounds(x, y, colW, h).build());
                y += pitch + 4;

                // Selected-preset cycler + Load/Delete.
                Button cycle = Button.builder(getPresetCycleText(), btn -> {
                    if (!presetList.isEmpty()) {
                        selectedPreset = (selectedPreset + 1) % presetList.size();
                        btn.setMessage(getPresetCycleText());
                    }
                }).bounds(x, y, colW, h).build();
                cycle.active = !presetList.isEmpty();
                addRenderableWidget(cycle);
                y += pitch;

                int half = (colW - 4) / 2;
                Button load = Button.builder(
                        Component.translatable("screen.assist-excavation.config.preset.load"),
                        btn -> loadPreset()).bounds(x, y, half, h).build();
                load.active = !presetList.isEmpty();
                addRenderableWidget(load);
                Button delete = Button.builder(
                        Component.translatable("screen.assist-excavation.config.preset.delete"),
                        btn -> deletePreset()).bounds(x + colW - half, y, half, h).build();
                delete.active = !presetList.isEmpty();
                addRenderableWidget(delete);
                y += pitch;
            }
            case TAB_FILTER -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getBlockFilterText,
                        () -> { blockFilterEnabled = !blockFilterEnabled; commitFilter(); }));
                y += pitch;

                // Add + Clear all share a row, so the search box costs no extra height.
                int halfW = (colW - gap) / 2;
                addRenderableWidget(Button.builder(
                        Component.translatable("screen.assist-excavation.config.filter.add"),
                        btn -> this.minecraft.setScreenAndShow(
                                new BlockPickerScreen(this, id -> { blockWhitelist.add(id); commitFilter(); })))
                        .bounds(x, y, halfW, h).build());
                Button clearAll = Button.builder(getFilterClearText(), btn -> {
                    if (clearAllArmed) {
                        blockWhitelist.clear();
                        commitFilter();
                        clearAllArmed = false;
                        filterScroll = 0;
                    } else {
                        clearAllArmed = true;
                    }
                    rebuildWidgets();
                }).bounds(x + colW - halfW, y, halfW, h).build();
                clearAll.active = !blockWhitelist.isEmpty();
                addRenderableWidget(clearAll);
                y += pitch;

                filterSearchBox = new EditBox(this.font, x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.filter.search_hint"));
                filterSearchBox.setHint(
                        Component.translatable("screen.assist-excavation.config.filter.search_hint"));
                filterSearchBox.setValue(filterSearch);
                filterSearchBox.setResponder(text -> {
                    if (!text.equals(filterSearch)) {
                        filterSearch = text;
                        filterScroll = 0; // a narrower list must never start mid-scroll
                        rebuildWidgets();
                    }
                });
                addRenderableWidget(filterSearchBox);
                y += pitch;

                // One row per matching whitelisted block; clicking a row removes it.
                List<String> matches = matchingWhitelist();
                if (filterScroll > Math.max(0, matches.size() - MAX_FILTER_ROWS)) {
                    filterScroll = Math.max(0, matches.size() - MAX_FILTER_ROWS);
                }
                int idx = 0;
                int shown = 0;
                for (String id : matches) {
                    if (idx++ < filterScroll) continue;
                    if (shown >= MAX_FILTER_ROWS) break;
                    final String entry = id;
                    addRenderableWidget(Button.builder(getFilterRowText(entry), btn -> {
                        blockWhitelist.remove(entry);
                        commitFilter();
                        rebuildWidgets();
                    }).bounds(x, y, colW, h).build());
                    y += pitch;
                    shown++;
                }
            }
            case TAB_AUTO -> {
                boolean hasBaritone = BaritoneBridge.isAvailable();

                Button lowHp = toggle(x, y, colW, h, this::getAutoLowHealthText,
                        () -> autoClearStopLowHealth = !autoClearStopLowHealth);
                lowHp.active = hasBaritone;
                addRenderableWidget(lowHp);
                y += pitch;

                AutoHealthSlider hpSlider = new AutoHealthSlider(x, y, colW, h, getAutoHealthText(),
                        (double) (autoClearHealthThreshold - Common.MIN_AUTOCLEAR_HEALTH)
                                / (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH));
                hpSlider.active = hasBaritone;
                addRenderableWidget(hpSlider);
                y += pitch;

                Button invFull = toggle(x, y, colW, h, this::getAutoInventoryText,
                        () -> autoClearStopInventoryFull = !autoClearStopInventoryFull);
                invFull.active = hasBaritone;
                addRenderableWidget(invFull);
                y += pitch;

                Button noTargets = toggle(x, y, colW, h, this::getAutoNoTargetsText,
                        () -> autoClearStopNoTargets = !autoClearStopNoTargets);
                noTargets.active = hasBaritone;
                addRenderableWidget(noTargets);
                y += pitch;

                Button explore = toggle(x, y, colW, h, this::getAutoExploreText,
                        () -> autoClearExplore = !autoClearExplore);
                explore.active = hasBaritone;
                addRenderableWidget(explore);
                y += pitch;

                autoClearQuantityBox = new EditBox(this.font, x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.autoclear.quantity_hint"));
                autoClearQuantityBox.setMaxLength(5);
                autoClearQuantityBox.setHint(Component.translatable("screen.assist-excavation.config.autoclear.quantity_hint"));
                autoClearQuantityBox.setValue(Integer.toString(autoClearQuantity));
                // Digits-only, coerced in the responder (EditBox has no setFilter in this mapping):
                // any non-numeric / empty input reads as 0 (= unlimited), clamped again on save.
                autoClearQuantityBox.setResponder(s -> {
                    int parsed = 0;
                    if (!s.isEmpty()) {
                        try {
                            parsed = Integer.parseInt(s.trim());
                        } catch (NumberFormatException ignored) {
                            parsed = 0;
                        }
                    }
                    autoClearQuantity = parsed;
                });
                autoClearQuantityBox.setEditable(hasBaritone);
                addRenderableWidget(autoClearQuantityBox);
                y += pitch;

                Button cleanup = toggle(x, y, colW, h, this::getRegionCleanupText,
                        () -> regionClearCleanup = !regionClearCleanup);
                cleanup.active = hasBaritone;
                addRenderableWidget(cleanup);
                y += pitch;
            }
            case TAB_REPAIR -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getRepairEnabledText,
                        () -> autoRepairEnabled = !autoRepairEnabled));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_AUTOREPAIR_PCT, Common.MAX_AUTOREPAIR_PCT, autoRepairThresholdPct,
                        v -> autoRepairThresholdPct = v, this::getRepairThresholdText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_AUTOREPAIR_TARGET_PCT, Common.MAX_AUTOREPAIR_TARGET_PCT,
                        autoRepairTargetPct, v -> autoRepairTargetPct = v, this::getRepairTargetText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_AUTOREPAIR_HEALTH, Common.MAX_AUTOREPAIR_HEALTH,
                        autoRepairHealthFloor, v -> autoRepairHealthFloor = v, this::getRepairHealthText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_AUTOREPAIR_TIMEOUT, Common.MAX_AUTOREPAIR_TIMEOUT,
                        autoRepairNoTargetSeconds, v -> autoRepairNoTargetSeconds = v,
                        this::getRepairTimeoutText));
                y += pitch;

                addRenderableWidget(toggle(x, y, colW, h, this::getRepairPreferNonMendingText,
                        () -> autoRepairPreferNonMending = !autoRepairPreferNonMending));
                y += pitch;

                addRenderableWidget(toggle(x, y, colW, h, this::getRepairAvoidSweepText,
                        () -> autoRepairAvoidSweep = !autoRepairAvoidSweep));
                y += pitch;
            }
            case TAB_STRIP -> {
                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_LENGTH, Common.MAX_STRIP_LENGTH, stripCorridorLength,
                        v -> stripCorridorLength = v, this::getStripLengthText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_SPACING, Common.MAX_STRIP_SPACING, stripBranchSpacing,
                        v -> stripBranchSpacing = v, this::getStripSpacingText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_BRANCH, Common.MAX_STRIP_BRANCH, stripBranchLength,
                        v -> stripBranchLength = v, this::getStripBranchText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_TORCH, Common.MAX_STRIP_TORCH, stripTorchInterval,
                        v -> stripTorchInterval = v, this::getStripTorchText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_HEALTH, Common.MAX_STRIP_HEALTH, stripHealthFloor,
                        v -> stripHealthFloor = v, this::getStripHealthText));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_STRIP_MOB_RADIUS, Common.MAX_STRIP_MOB_RADIUS, stripMobRadius,
                        v -> stripMobRadius = v, this::getStripMobText));
                y += pitch;

                addRenderableWidget(toggle(x, y, colW, h, this::getStripInventoryText,
                        () -> stripStopInventoryFull = !stripStopInventoryFull));
                y += pitch;
            }
            case TAB_SURVIVE -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getAutoEatText,
                        () -> autoEat = !autoEat));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_AUTOEAT_HUNGER, Common.MAX_AUTOEAT_HUNGER, autoEatHunger,
                        v -> autoEatHunger = v, this::getAutoEatHungerText));
                y += pitch;

                addRenderableWidget(toggle(x, y, colW, h, this::getRunDefenseText,
                        () -> runDefense = !runDefense));
                y += pitch;

                addRenderableWidget(new RepairSlider(x, y, colW, h,
                        Common.MIN_DEFENSE_RADIUS, Common.MAX_DEFENSE_RADIUS, runDefenseRadius,
                        v -> runDefenseRadius = v, this::getRunDefenseRadiusText));
                y += pitch;
            }
            default -> { }
        }

        // ---- Info line + Reset/Done row ----
        this.infoY = y + 2;
        int rowY = y + 10;
        int half = (colW - 4) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("screen.assist-excavation.config.reset"),
                btn -> resetConfig())
                .bounds(x, rowY, half, h).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.done"),
                btn -> {
                    saveConfig();
                    this.onClose();
                })
                .bounds(x + colW - half, rowY, half, h).build());
    }

    /** A button that flips/advances a setting via {@code onClick} and refreshes its own label. */
    private Button toggle(int x, int y, int w, int h, Supplier<MutableComponent> text, Runnable onClick) {
        return Button.builder(text.get(), btn -> {
            onClick.run();
            btn.setMessage(text.get());
        }).bounds(x, y, w, h).build();
    }

    private MutableComponent getPresetCycleText() {
        if (presetList.isEmpty()) {
            return Component.translatable("screen.assist-excavation.config.preset.none");
        }
        String name = presetList.get(Math.min(selectedPreset, presetList.size() - 1));
        return Component.translatable("screen.assist-excavation.config.preset.selected", name);
    }

    /** Save the current (pending) settings as a named preset. */
    private void savePreset() {
        if (presetNameBox == null) {
            return;
        }
        String name = presetNameBox.getValue().trim();
        if (name.isEmpty()) {
            return;
        }
        // Flush the pending UI values to the live config first, then store them under this name.
        saveConfig();
        ConfigManager.savePreset(name);
        presetList = ConfigManager.presetNames();
        selectedPreset = Math.max(0, presetList.indexOf(name));
        rebuildWidgets();
    }

    /** Apply the selected preset to the live config and reload it into the UI. */
    private void loadPreset() {
        if (presetList.isEmpty()) {
            return;
        }
        String name = presetList.get(Math.min(selectedPreset, presetList.size() - 1));
        if (ConfigManager.applyPreset(name)) {
            loadFromCommon();
        }
        rebuildWidgets();
    }

    /** Delete the selected preset. */
    private void deletePreset() {
        if (presetList.isEmpty()) {
            return;
        }
        String name = presetList.get(Math.min(selectedPreset, presetList.size() - 1));
        ConfigManager.deletePreset(name);
        presetList = ConfigManager.presetNames();
        if (selectedPreset >= presetList.size()) {
            selectedPreset = 0;
        }
        rebuildWidgets();
    }

    /**
     * Block-filter edits (enable toggle, picker add, row remove, clear-all) apply to the live
     * {@link Common} config and persist immediately, rather than deferring to Done. Without this,
     * a block added through the picker is silently discarded when the screen is closed with Escape
     * (which does not call {@link #saveConfig()}), so "add a block" appeared to do nothing.
     */
    private void commitFilter() {
        Common.setBlockFilterEnabled(blockFilterEnabled);
        Common.setBlockWhitelist(blockWhitelist);
        ConfigManager.save();
    }

    private void saveConfig() {
        Common.setDelayTicks(delayTicks);
        Common.setReach(reach);
        Common.setExcavationMode(excavationMode);
        Common.setTunnel3x3(tunnel3x3);
        Common.setAutoToolSwitch(autoToolSwitch);
        Common.setFastInstantBreak(fastInstantBreak);
        Common.setAutoBridge(autoBridge);
        Common.setDurabilityThreshold(durabilityThreshold);
        Common.setProtectEnchanted(protectEnchanted);
        Common.setRestockTools(restockTools);
        Common.setRestockBlocks(restockBlocks);
        Common.setProtectBlockEntities(protectBlockEntities);
        Common.setServerSafe(serverSafe);
        Common.setPreviewOverlay(previewOverlay);
        Common.setLavaGuard(lavaGuard);
        Common.setLavaGuardRadius(lavaGuardRadius);
        Common.setHudStats(hudStats);
        Common.setBlockFilterEnabled(blockFilterEnabled);
        Common.setBlockWhitelist(blockWhitelist);
        Common.setAutoClearStopLowHealth(autoClearStopLowHealth);
        Common.setAutoClearHealthThreshold(autoClearHealthThreshold);
        Common.setAutoClearStopInventoryFull(autoClearStopInventoryFull);
        Common.setAutoClearStopNoTargets(autoClearStopNoTargets);
        Common.setAutoClearQuantity(autoClearQuantity);
        Common.setAutoClearExplore(autoClearExplore);
        Common.setRegionClearCleanup(regionClearCleanup);
        Common.setAutoEat(autoEat);
        Common.setAutoEatHunger(autoEatHunger);
        Common.setRunDefense(runDefense);
        Common.setRunDefenseRadius(runDefenseRadius);
        Common.setAutoRepairEnabled(autoRepairEnabled);
        Common.setAutoRepairThresholdPct(autoRepairThresholdPct);
        Common.setAutoRepairTargetPct(autoRepairTargetPct);
        Common.setAutoRepairHealthFloor(autoRepairHealthFloor);
        Common.setAutoRepairNoTargetSeconds(autoRepairNoTargetSeconds);
        Common.setAutoRepairPreferNonMending(autoRepairPreferNonMending);
        Common.setAutoRepairAvoidSweep(autoRepairAvoidSweep);
        Common.setStripCorridorLength(stripCorridorLength);
        Common.setStripBranchSpacing(stripBranchSpacing);
        Common.setStripBranchLength(stripBranchLength);
        Common.setStripTorchInterval(stripTorchInterval);
        Common.setStripHealthFloor(stripHealthFloor);
        Common.setStripMobRadius(stripMobRadius);
        Common.setStripStopInventoryFull(stripStopInventoryFull);
        // Persist to disk so settings survive a restart.
        ConfigManager.save();
    }

    private void resetConfig() {
        delayTicks = 0;
        reach = 1;
        excavationMode = 0;
        tunnel3x3 = false;
        autoToolSwitch = true;
        fastInstantBreak = true;
        autoBridge = false;
        durabilityThreshold = 0;
        protectEnchanted = true;
        restockTools = true;
        restockBlocks = true;
        protectBlockEntities = true;
        serverSafe = false;
        previewOverlay = false;
        lavaGuard = false;
        lavaGuardRadius = 4;
        hudStats = false;
        blockFilterEnabled = false;
        blockWhitelist.clear();
        autoClearStopLowHealth = true;
        autoClearHealthThreshold = 6;
        autoClearStopInventoryFull = true;
        autoClearStopNoTargets = true;
        autoClearQuantity = 0;
        autoClearExplore = false;
        regionClearCleanup = true;
        autoEat = true;
        autoEatHunger = 14;
        runDefense = true;
        runDefenseRadius = 6;
        filterScroll = 0;
        filterSearch = "";
        clearAllArmed = false;
        // Rebuild so sliders/toggles on the current tab reflect the reset values.
        rebuildWidgets();
    }

    private MutableComponent onOff(String key, boolean value) {
        return Component.translatable(key, Component.translatable(value ? "options.on" : "options.off"));
    }

    private MutableComponent getExcavationModeText() {
        return Component.translatable("screen.assist-excavation.config.excavationMode",
                Component.translatable("screen.assist-excavation.config.excavationMode." + excavationMode));
    }

    private MutableComponent getTunnelSizeText() {
        return Component.translatable("screen.assist-excavation.config.tunnel3x3",
                Component.translatable(tunnel3x3
                        ? "screen.assist-excavation.config.tunnel3x3.wide"
                        : "screen.assist-excavation.config.tunnel3x3.narrow"));
    }

    private MutableComponent getDurabilityText() {
        if (durabilityThreshold <= 0) {
            return Component.translatable("screen.assist-excavation.config.durability",
                    Component.translatable("screen.assist-excavation.config.durability.off"));
        }
        return Component.translatable("screen.assist-excavation.config.durability", durabilityThreshold);
    }

    private MutableComponent getAutoToolText() {
        return onOff("screen.assist-excavation.config.autoTool", autoToolSwitch);
    }

    private MutableComponent getFastBreakText() {
        return onOff("screen.assist-excavation.config.fastBreak", fastInstantBreak);
    }

    private MutableComponent getAutoBridgeText() {
        return onOff("screen.assist-excavation.config.autoBridge", autoBridge);
    }

    private MutableComponent getProtectEnchantedText() {
        return onOff("screen.assist-excavation.config.protectEnchanted", protectEnchanted);
    }

    private MutableComponent getRestockText() {
        return onOff("screen.assist-excavation.config.restockTools", restockTools);
    }

    private MutableComponent getRestockBlocksText() {
        return onOff("screen.assist-excavation.config.restockBlocks", restockBlocks);
    }

    private MutableComponent getProtectContainersText() {
        return onOff("screen.assist-excavation.config.protectBlockEntities", protectBlockEntities);
    }

    private MutableComponent getServerSafeText() {
        return onOff("screen.assist-excavation.config.serverSafe", serverSafe);
    }

    private MutableComponent getPreviewText() {
        return onOff("screen.assist-excavation.config.preview", previewOverlay);
    }

    private MutableComponent getLavaGuardText() {
        return onOff("screen.assist-excavation.config.lavaGuard", lavaGuard);
    }

    private MutableComponent getLavaRadiusText() {
        return Component.translatable("screen.assist-excavation.config.lavaRadius", lavaGuardRadius);
    }

    private MutableComponent getStatsHudText() {
        return onOff("screen.assist-excavation.config.hudStats", hudStats);
    }

    private MutableComponent getBlockFilterText() {
        return onOff("screen.assist-excavation.config.filter", blockFilterEnabled);
    }

    private MutableComponent getRepairAvoidSweepText() {
        return onOff("screen.assist-excavation.config.autorepair.avoidSweep", autoRepairAvoidSweep);
    }

    private MutableComponent getStripLengthText() {
        return stripCorridorLength == 0
                ? Component.translatable("screen.assist-excavation.config.strip.length_unlimited")
                : Component.translatable("screen.assist-excavation.config.strip.length", stripCorridorLength);
    }

    private MutableComponent getStripSpacingText() {
        return Component.translatable("screen.assist-excavation.config.strip.spacing", stripBranchSpacing);
    }

    private MutableComponent getStripBranchText() {
        return stripBranchLength == 0
                ? Component.translatable("screen.assist-excavation.config.strip.branch_off")
                : Component.translatable("screen.assist-excavation.config.strip.branch", stripBranchLength);
    }

    private MutableComponent getStripTorchText() {
        return stripTorchInterval == 0
                ? Component.translatable("screen.assist-excavation.config.strip.torch_off")
                : Component.translatable("screen.assist-excavation.config.strip.torch", stripTorchInterval);
    }

    private MutableComponent getStripHealthText() {
        String hearts = String.format(java.util.Locale.ROOT, "%.1f", stripHealthFloor / 2.0);
        return Component.translatable("screen.assist-excavation.config.strip.health", hearts);
    }

    private MutableComponent getStripMobText() {
        return stripMobRadius == 0
                ? Component.translatable("screen.assist-excavation.config.strip.mob_off")
                : Component.translatable("screen.assist-excavation.config.strip.mob", stripMobRadius);
    }

    private MutableComponent getStripInventoryText() {
        return onOff("screen.assist-excavation.config.strip.inventoryFull", stripStopInventoryFull);
    }

    private MutableComponent getRepairEnabledText() {
        return onOff("screen.assist-excavation.config.autorepair.enabled", autoRepairEnabled);
    }

    private MutableComponent getRepairThresholdText() {
        return Component.translatable("screen.assist-excavation.config.autorepair.threshold",
                autoRepairThresholdPct);
    }

    private MutableComponent getRepairTargetText() {
        return Component.translatable("screen.assist-excavation.config.autorepair.target",
                autoRepairTargetPct);
    }

    private MutableComponent getRepairHealthText() {
        String hearts = String.format(java.util.Locale.ROOT, "%.1f", autoRepairHealthFloor / 2.0);
        return Component.translatable("screen.assist-excavation.config.autorepair.healthFloor", hearts);
    }

    private MutableComponent getRepairTimeoutText() {
        return Component.translatable("screen.assist-excavation.config.autorepair.timeout",
                autoRepairNoTargetSeconds);
    }

    private MutableComponent getRepairPreferNonMendingText() {
        return onOff("screen.assist-excavation.config.autorepair.preferNonMending",
                autoRepairPreferNonMending);
    }

    private MutableComponent getAutoLowHealthText() {
        return onOff("screen.assist-excavation.config.autoclear.lowHealth", autoClearStopLowHealth);
    }

    private MutableComponent getAutoHealthText() {
        // Health is a 0-20 half-heart scale; show the floor in hearts.
        String hearts = String.format(java.util.Locale.ROOT, "%.1f", autoClearHealthThreshold / 2.0);
        return Component.translatable("screen.assist-excavation.config.autoclear.healthThreshold", hearts);
    }

    private MutableComponent getAutoInventoryText() {
        return onOff("screen.assist-excavation.config.autoclear.inventoryFull", autoClearStopInventoryFull);
    }

    private MutableComponent getAutoNoTargetsText() {
        return onOff("screen.assist-excavation.config.autoclear.noTargets", autoClearStopNoTargets);
    }

    private MutableComponent getAutoExploreText() {
        return onOff("screen.assist-excavation.config.autoclear.explore", autoClearExplore);
    }

    private MutableComponent getRegionCleanupText() {
        return onOff("screen.assist-excavation.config.regionclear.cleanup", regionClearCleanup);
    }

    private MutableComponent getAutoEatText() {
        return onOff("screen.assist-excavation.config.survive.autoEat", autoEat);
    }

    private MutableComponent getAutoEatHungerText() {
        return Component.translatable("screen.assist-excavation.config.survive.eatHunger", autoEatHunger);
    }

    private MutableComponent getRunDefenseText() {
        return onOff("screen.assist-excavation.config.survive.defense", runDefense);
    }

    private MutableComponent getRunDefenseRadiusText() {
        return Component.translatable("screen.assist-excavation.config.survive.defenseRadius", runDefenseRadius);
    }

    /**
     * Whitelist entries matching the search box, in list order. Matches case-insensitively against
     * both the raw block id and its localised display name, so "gold" and "deepslate" both work.
     */
    private List<String> matchingWhitelist() {
        List<String> all = new ArrayList<>(blockWhitelist);
        String needle = filterSearch.trim().toLowerCase(java.util.Locale.ROOT);
        if (needle.isEmpty()) {
            return all;
        }
        List<String> out = new ArrayList<>();
        for (String id : all) {
            if (id.toLowerCase(java.util.Locale.ROOT).contains(needle)
                    || blockDisplayName(id).getString().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                out.add(id);
            }
        }
        return out;
    }

    /** Localised block name for an id, falling back to the raw id when it can't be resolved. */
    private Component blockDisplayName(String id) {
        Identifier ident = Identifier.tryParse(id);
        Block block = ident != null
                ? BuiltInRegistries.BLOCK.getOptional(ident).orElse(null) : null;
        return block != null ? block.getName() : Component.literal(id);
    }

    /** Clear-all label: swaps to a confirm prompt once the button is armed. */
    private MutableComponent getFilterClearText() {
        return Component.translatable(clearAllArmed
                ? "screen.assist-excavation.config.filter.clear_confirm"
                : "screen.assist-excavation.config.filter.clear");
    }

    /** Row label: "✕ &lt;block display name&gt;", falling back to the raw id if unresolvable. */
    private Component getFilterRowText(String id) {
        return Component.translatable("screen.assist-excavation.config.filter.entry",
                blockDisplayName(id));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (category == TAB_FILTER && matchingWhitelist().size() > MAX_FILTER_ROWS) {
            int maxScroll = matchingWhitelist().size() - MAX_FILTER_ROWS;
            int next = Math.max(0, Math.min(maxScroll, filterScroll - (int) Math.signum(scrollY)));
            if (next != filterScroll) {
                filterScroll = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        extractor.centeredText(this.font,
                Component.translatable("screen.assist-excavation.config.title"),
                this.width / 2, 15, 0xFFFFFF);

        // On the Auto tab with no Baritone, the "Requires Baritone" hint takes the info line; skip
        // the real-reach readout there so the two don't stack.
        boolean autoHint = category == TAB_AUTO && !BaritoneBridge.isAvailable();

        if (!autoHint && this.minecraft != null && this.minecraft.player != null) {
            double realReach = this.minecraft.player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
            extractor.centeredText(this.font,
                    Component.translatable("screen.assist-excavation.config.real_reach", String.format("%.2f", realReach)),
                    this.width / 2, this.infoY, 0xAAAAAA);
        }

        if (category == TAB_FILTER && blockWhitelist.isEmpty()) {
            extractor.centeredText(this.font,
                    Component.translatable("screen.assist-excavation.config.filter.empty"),
                    this.width / 2, this.infoY - 12, 0xAAAAAA);
        }

        if (autoHint) {
            // Draw on the info line (below the controls, above Reset/Done), NOT infoY-12, which on
            // this taller six-control tab would land on top of the last (Quantity) control.
            extractor.centeredText(this.font,
                    Component.translatable("screen.assist-excavation.config.autoclear.requires_baritone"),
                    this.width / 2, this.infoY, 0xFFAA55);
        }
    }

    // Custom slider for delayTicks (0..MAX_DELAY_TICKS)
    private class DelayTicksSlider extends AbstractSliderButton {
        public DelayTicksSlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            delayTicks = (int) Math.round(value * Common.MAX_DELAY_TICKS);
        }

        @Override
        protected void updateMessage() {
            delayTicks = (int) Math.round(this.value * Common.MAX_DELAY_TICKS);
            this.setMessage(Component.translatable("screen.assist-excavation.config.delayTicks", delayTicks));
        }

        @Override
        protected void applyValue() {
        }
    }

    // Custom slider for reach (MIN_REACH..MAX_REACH)
    private class ReachSlider extends AbstractSliderButton {
        public ReachSlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            reach = (int) Math.round(value * (Common.MAX_REACH - 1)) + 1;
        }

        @Override
        protected void updateMessage() {
            reach = (int) Math.round(this.value * (Common.MAX_REACH - 1)) + 1;
            this.setMessage(Component.translatable("screen.assist-excavation.config.reach", reach));
        }

        @Override
        protected void applyValue() {
        }
    }

    // Custom slider for the durability guard (0..MAX_DURABILITY, 0 = off)
    private class DurabilitySlider extends AbstractSliderButton {
        public DurabilitySlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            durabilityThreshold = (int) Math.round(value * Common.MAX_DURABILITY);
        }

        @Override
        protected void updateMessage() {
            durabilityThreshold = (int) Math.round(this.value * Common.MAX_DURABILITY);
            this.setMessage(getDurabilityText());
        }

        @Override
        protected void applyValue() {
        }
    }

    // Custom slider for the lava-guard scan radius (MIN_LAVA_GUARD_RADIUS..MAX_LAVA_GUARD_RADIUS)
    private class LavaRadiusSlider extends AbstractSliderButton {
        public LavaRadiusSlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            lavaGuardRadius = (int) Math.round(value
                    * (Common.MAX_LAVA_GUARD_RADIUS - Common.MIN_LAVA_GUARD_RADIUS))
                    + Common.MIN_LAVA_GUARD_RADIUS;
        }

        @Override
        protected void updateMessage() {
            lavaGuardRadius = (int) Math.round(this.value
                    * (Common.MAX_LAVA_GUARD_RADIUS - Common.MIN_LAVA_GUARD_RADIUS))
                    + Common.MIN_LAVA_GUARD_RADIUS;
            this.setMessage(getLavaRadiusText());
        }

        @Override
        protected void applyValue() {
        }
    }

    /**
     * Integer slider for the Auto-Repair tab. Writes through {@code sink} and pulls its label from
     * {@code label}, so one class covers all four ranges instead of four near-identical ones.
     */
    private class RepairSlider extends AbstractSliderButton {
        private final int min;
        private final int max;
        private final java.util.function.IntConsumer sink;
        private final Supplier<MutableComponent> label;

        RepairSlider(int x, int y, int width, int height, int min, int max, int current,
                     java.util.function.IntConsumer sink, Supplier<MutableComponent> label) {
            super(x, y, width, height, label.get(), (double) (current - min) / (max - min));
            this.min = min;
            this.max = max;
            this.sink = sink;
            this.label = label;
        }

        @Override
        protected void updateMessage() {
            if (sink == null) {
                return; // called from the super constructor, before our fields exist
            }
            sink.accept((int) Math.round(this.value * (max - min)) + min);
            this.setMessage(label.get());
        }

        @Override
        protected void applyValue() {
        }
    }

    // Custom slider for the Auto-Clear health floor (MIN_AUTOCLEAR_HEALTH..MAX_AUTOCLEAR_HEALTH)
    private class AutoHealthSlider extends AbstractSliderButton {
        public AutoHealthSlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            autoClearHealthThreshold = (int) Math.round(value
                    * (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH))
                    + Common.MIN_AUTOCLEAR_HEALTH;
        }

        @Override
        protected void updateMessage() {
            autoClearHealthThreshold = (int) Math.round(this.value
                    * (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH))
                    + Common.MIN_AUTOCLEAR_HEALTH;
            this.setMessage(getAutoHealthText());
        }

        @Override
        protected void applyValue() {
        }
    }
}
