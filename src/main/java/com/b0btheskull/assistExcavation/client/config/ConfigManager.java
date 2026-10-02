package com.b0btheskull.assistExcavation.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.b0btheskull.assistExcavation.client.AssistExcavationClient;
import com.b0btheskull.assistExcavation.client.Common;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads/saves {@link Common} settings to {@code config/assist-excavation.json} so they survive
 * a game restart. The on-disk shape is a flat POJO ({@link ConfigData}); everything funnels
 * through {@link Common} at runtime.
 */
public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("assist-excavation.json");
    private static final Path PRESET_FILE =
            FabricLoader.getInstance().getConfigDir().resolve("assist-excavation-presets.json");
    private static final Type PRESET_MAP_TYPE =
            new TypeToken<LinkedHashMap<String, ConfigData>>() { }.getType();

    private ConfigManager() {
    }

    /** Mirror of the persisted fields. Field names are the JSON keys. */
    public static final class ConfigData {
        int delayTicks = 0;
        int reach = 1;
        int excavationMode = 0;
        boolean tunnel3x3 = false;
        boolean autoToolSwitch = true;
        boolean fastInstantBreak = true;
        boolean autoBridge = false;
        int durabilityThreshold = 0;
        boolean protectEnchanted = true;
        boolean restockTools = true;
        boolean restockBlocks = true;
        boolean protectBlockEntities = true;
        List<String> blockBlacklist = new ArrayList<>();
        boolean blockFilterEnabled = false;
        List<String> blockWhitelist = new ArrayList<>();
        boolean serverSafe = false;
        boolean previewOverlay = false;
        boolean lavaGuard = false;
        int lavaGuardRadius = 4;
        boolean hudStats = false;
        boolean autoClearStopLowHealth = true;
        int autoClearHealthThreshold = 6;
        boolean autoClearStopInventoryFull = true;
        boolean autoClearStopNoTargets = true;
        int autoClearQuantity = 0;
        boolean autoClearExplore = false;
        boolean autoRepairEnabled = false;
        int autoRepairThresholdPct = 25;
        int autoRepairTargetPct = 100;
        int autoRepairHealthFloor = 8;
        int autoRepairNoTargetSeconds = 10;
        boolean autoRepairPreferNonMending = true;
        boolean autoRepairAvoidSweep = true;
        int stripCorridorLength = 0;
        int stripBranchSpacing = 3;
        int stripBranchLength = 12;
        int stripTorchInterval = 8;
        int stripHealthFloor = 10;
        int stripMobRadius = 8;
        boolean stripStopInventoryFull = true;
        boolean regionClearCleanup = true;
        boolean autoEat = true;
        int autoEatHunger = 14;
        boolean runDefense = true;
        int runDefenseRadius = 6;
    }

    /** Read the file into {@link Common}. Writes defaults if the file is missing or unreadable. */
    public static void load() {
        if (!Files.exists(FILE)) {
            save();
            return;
        }
        try (Reader r = Files.newBufferedReader(FILE)) {
            ConfigData data = GSON.fromJson(r, ConfigData.class);
            if (data == null) {
                data = new ConfigData();
            }
            apply(data);
        } catch (Exception e) {
            AssistExcavationClient.LOGGER.warn("Failed to read config, using defaults", e);
        }
    }

    /** Write the current {@link Common} values to disk. */
    public static void save() {
        ConfigData data = snapshot();
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer w = Files.newBufferedWriter(FILE)) {
                GSON.toJson(data, w);
            }
        } catch (IOException e) {
            AssistExcavationClient.LOGGER.warn("Failed to write config", e);
        }
    }

    private static void apply(ConfigData d) {
        Common.setDelayTicks(d.delayTicks);
        Common.setReach(d.reach);
        Common.setExcavationMode(d.excavationMode);
        Common.setTunnel3x3(d.tunnel3x3);
        Common.setAutoToolSwitch(d.autoToolSwitch);
        Common.setFastInstantBreak(d.fastInstantBreak);
        Common.setAutoBridge(d.autoBridge);
        Common.setDurabilityThreshold(d.durabilityThreshold);
        Common.setProtectEnchanted(d.protectEnchanted);
        Common.setRestockTools(d.restockTools);
        Common.setRestockBlocks(d.restockBlocks);
        Common.setProtectBlockEntities(d.protectBlockEntities);
        Common.setBlockBlacklist(d.blockBlacklist);
        Common.setBlockFilterEnabled(d.blockFilterEnabled);
        Common.setBlockWhitelist(d.blockWhitelist);
        Common.setServerSafe(d.serverSafe);
        Common.setPreviewOverlay(d.previewOverlay);
        Common.setLavaGuard(d.lavaGuard);
        Common.setLavaGuardRadius(d.lavaGuardRadius);
        Common.setHudStats(d.hudStats);
        Common.setAutoClearStopLowHealth(d.autoClearStopLowHealth);
        Common.setAutoClearHealthThreshold(d.autoClearHealthThreshold);
        Common.setAutoClearStopInventoryFull(d.autoClearStopInventoryFull);
        Common.setAutoClearStopNoTargets(d.autoClearStopNoTargets);
        Common.setAutoClearQuantity(d.autoClearQuantity);
        Common.setAutoClearExplore(d.autoClearExplore);
        Common.setAutoRepairEnabled(d.autoRepairEnabled);
        Common.setAutoRepairThresholdPct(d.autoRepairThresholdPct);
        Common.setAutoRepairTargetPct(d.autoRepairTargetPct);
        Common.setAutoRepairHealthFloor(d.autoRepairHealthFloor);
        Common.setAutoRepairNoTargetSeconds(d.autoRepairNoTargetSeconds);
        Common.setAutoRepairPreferNonMending(d.autoRepairPreferNonMending);
        Common.setAutoRepairAvoidSweep(d.autoRepairAvoidSweep);
        Common.setStripCorridorLength(d.stripCorridorLength);
        Common.setStripBranchSpacing(d.stripBranchSpacing);
        Common.setStripBranchLength(d.stripBranchLength);
        Common.setStripTorchInterval(d.stripTorchInterval);
        Common.setStripHealthFloor(d.stripHealthFloor);
        Common.setStripMobRadius(d.stripMobRadius);
        Common.setStripStopInventoryFull(d.stripStopInventoryFull);
        Common.setRegionClearCleanup(d.regionClearCleanup);
        Common.setAutoEat(d.autoEat);
        Common.setAutoEatHunger(d.autoEatHunger);
        Common.setRunDefense(d.runDefense);
        Common.setRunDefenseRadius(d.runDefenseRadius);
    }

    // ---- Named presets (stored separately in assist-excavation-presets.json) ----

    /** All saved presets, name -&gt; config. Empty map if the file is missing or unreadable. */
    public static Map<String, ConfigData> loadPresets() {
        if (!Files.exists(PRESET_FILE)) {
            return new LinkedHashMap<>();
        }
        try (Reader r = Files.newBufferedReader(PRESET_FILE)) {
            Map<String, ConfigData> m = GSON.fromJson(r, PRESET_MAP_TYPE);
            return m != null ? m : new LinkedHashMap<>();
        } catch (Exception e) {
            AssistExcavationClient.LOGGER.warn("Failed to read presets, ignoring", e);
            return new LinkedHashMap<>();
        }
    }

    private static void writePresets(Map<String, ConfigData> presets) {
        try {
            Files.createDirectories(PRESET_FILE.getParent());
            try (Writer w = Files.newBufferedWriter(PRESET_FILE)) {
                GSON.toJson(presets, w);
            }
        } catch (IOException e) {
            AssistExcavationClient.LOGGER.warn("Failed to write presets", e);
        }
    }

    /** Preset names, case-insensitively sorted. */
    public static List<String> presetNames() {
        List<String> names = new ArrayList<>(loadPresets().keySet());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** Save the current live {@link Common} settings under {@code name} (overwrites an existing one). */
    public static void savePreset(String name) {
        Map<String, ConfigData> presets = loadPresets();
        presets.put(name, snapshot());
        writePresets(presets);
    }

    /** Remove a preset by name. */
    public static void deletePreset(String name) {
        Map<String, ConfigData> presets = loadPresets();
        if (presets.remove(name) != null) {
            writePresets(presets);
        }
    }

    /** Apply a saved preset to {@link Common} and persist it as the active config. */
    public static boolean applyPreset(String name) {
        ConfigData d = loadPresets().get(name);
        if (d == null) {
            return false;
        }
        apply(d);
        save();
        return true;
    }

    private static ConfigData snapshot() {
        ConfigData d = new ConfigData();
        d.delayTicks = Common.getDelayTicks();
        d.reach = Common.getReach();
        d.excavationMode = Common.getExcavationMode();
        d.tunnel3x3 = Common.isTunnel3x3();
        d.autoToolSwitch = Common.isAutoToolSwitch();
        d.fastInstantBreak = Common.isFastInstantBreak();
        d.autoBridge = Common.isAutoBridge();
        d.durabilityThreshold = Common.getDurabilityThreshold();
        d.protectEnchanted = Common.isProtectEnchanted();
        d.restockTools = Common.isRestockTools();
        d.restockBlocks = Common.isRestockBlocks();
        d.protectBlockEntities = Common.isProtectBlockEntities();
        d.blockBlacklist = new ArrayList<>(Common.getBlockBlacklist());
        d.blockFilterEnabled = Common.isBlockFilterEnabled();
        d.blockWhitelist = new ArrayList<>(Common.getBlockWhitelist());
        d.serverSafe = Common.isServerSafe();
        d.previewOverlay = Common.isPreviewOverlay();
        d.lavaGuard = Common.isLavaGuard();
        d.lavaGuardRadius = Common.getLavaGuardRadius();
        d.hudStats = Common.isHudStats();
        d.autoClearStopLowHealth = Common.isAutoClearStopLowHealth();
        d.autoClearHealthThreshold = Common.getAutoClearHealthThreshold();
        d.autoClearStopInventoryFull = Common.isAutoClearStopInventoryFull();
        d.autoClearStopNoTargets = Common.isAutoClearStopNoTargets();
        d.autoClearQuantity = Common.getAutoClearQuantity();
        d.autoClearExplore = Common.isAutoClearExplore();
        d.autoRepairEnabled = Common.isAutoRepairEnabled();
        d.autoRepairThresholdPct = Common.getAutoRepairThresholdPct();
        d.autoRepairTargetPct = Common.getAutoRepairTargetPct();
        d.autoRepairHealthFloor = Common.getAutoRepairHealthFloor();
        d.autoRepairNoTargetSeconds = Common.getAutoRepairNoTargetSeconds();
        d.autoRepairPreferNonMending = Common.isAutoRepairPreferNonMending();
        d.autoRepairAvoidSweep = Common.isAutoRepairAvoidSweep();
        d.stripCorridorLength = Common.getStripCorridorLength();
        d.stripBranchSpacing = Common.getStripBranchSpacing();
        d.stripBranchLength = Common.getStripBranchLength();
        d.stripTorchInterval = Common.getStripTorchInterval();
        d.stripHealthFloor = Common.getStripHealthFloor();
        d.stripMobRadius = Common.getStripMobRadius();
        d.stripStopInventoryFull = Common.isStripStopInventoryFull();
        d.regionClearCleanup = Common.isRegionClearCleanup();
        d.autoEat = Common.isAutoEat();
        d.autoEatHunger = Common.getAutoEatHunger();
        d.runDefense = Common.isRunDefense();
        d.runDefenseRadius = Common.getRunDefenseRadius();
        return d;
    }
}
