package com.b0btheskull.assistExcavation.client;

import java.util.LinkedHashSet;
import java.util.Set;

public class Common {
    // Allowed value ranges
    public static final int MIN_DELAY_TICKS = 0;      // minimum delay
    public static final int MAX_DELAY_TICKS = 40;     // maximum delay
    public static final int MIN_REACH = 1;            // minimum reach
    public static final int MAX_REACH = 6;            // maximum reach
    public static final int MIN_EXCAVATION_MODE = 0;  // minimum excavation mode
    public static final int MAX_EXCAVATION_MODE = 3;  // 0=rectangle 1=sphere 2=tunnel 3=vein
    public static final int MIN_DURABILITY = 0;       // 0 = guard disabled
    public static final int MAX_DURABILITY = 200;
    public static final int MIN_LAVA_GUARD_RADIUS = 1; // lava-guard scan radius bounds
    public static final int MAX_LAVA_GUARD_RADIUS = 6;
    public static final int MIN_AUTOCLEAR_HEALTH = 1;    // Auto-Clear health floor bounds (0-20 scale)
    public static final int MAX_AUTOCLEAR_HEALTH = 19;
    public static final int MIN_AUTOCLEAR_QUANTITY = 0;  // 0 = unlimited
    public static final int MAX_AUTOCLEAR_QUANTITY = 4096;
    public static final int MIN_AUTOREPAIR_PCT = 1;         // engage threshold, % of max durability
    public static final int MAX_AUTOREPAIR_PCT = 99;
    public static final int MIN_AUTOREPAIR_TARGET_PCT = 50; // repair-until target, % of max durability
    public static final int MAX_AUTOREPAIR_TARGET_PCT = 100;
    public static final int MIN_AUTOREPAIR_HEALTH = 1;      // health floor bounds (0-20 scale)
    public static final int MAX_AUTOREPAIR_HEALTH = 19;
    public static final int MIN_AUTOREPAIR_TIMEOUT = 1;     // "no silverfish seen" timeout, seconds
    public static final int MAX_AUTOREPAIR_TIMEOUT = 60;
    public static final int MIN_STRIP_LENGTH = 0;           // 0 = unlimited corridor
    public static final int MAX_STRIP_LENGTH = 4096;
    public static final int MIN_STRIP_SPACING = 2;          // blocks of corridor between ribs
    public static final int MAX_STRIP_SPACING = 16;
    public static final int MIN_STRIP_BRANCH = 0;           // 0 = no ribs, corridor only
    public static final int MAX_STRIP_BRANCH = 64;
    public static final int MIN_STRIP_TORCH = 0;            // 0 = don't place torches
    public static final int MAX_STRIP_TORCH = 32;
    public static final int MIN_STRIP_HEALTH = 1;           // health floor (0-20 scale)
    public static final int MAX_STRIP_HEALTH = 19;
    public static final int MIN_STRIP_MOB_RADIUS = 0;       // 0 = don't stop for mobs
    public static final int MAX_STRIP_MOB_RADIUS = 16;
    public static final int MIN_AUTOEAT_HUNGER = 1;         // eat at/below this food level (0-20)
    public static final int MAX_AUTOEAT_HUNGER = 19;
    public static final int MIN_DEFENSE_RADIUS = 2;         // hostile distance that pauses a Baritone run
    public static final int MAX_DEFENSE_RADIUS = 16;

    private static Integer delayTicks = 0;            // default delay between blocks
    private static Integer reach = 1;                 // default reach
    private static Integer excavationMode = 0;        // default: rectangle range
    private static boolean tunnel3x3 = false;         // tunnel cross-section: false=1x2, true=3x3
    private static boolean autoToolSwitch = true;     // switch to the fastest tool (default on)
    private static boolean fastInstantBreak = true;   // break multiple instant blocks per tick (default on)
    private static boolean autoBridge = false;        // auto-place a block under your feet (default off)

    // Tool-safety guard
    private static Integer durabilityThreshold = 0;   // stop using a tool at/below this remaining durability (0=off)
    private static boolean protectEnchanted = true;   // never auto-switch away from Silk Touch / Fortune tools
    private static boolean restockTools = true;        // when a tool hits the durability guard, pull a fresh one from the inventory
    private static boolean restockBlocks = true;       // pull building blocks (e.g. netherrack) from the inventory for lava-guard/auto-bridge

    // Block protection (blacklist)
    private static boolean protectBlockEntities = true;            // never break chests, spawners, etc.
    private static final Set<String> blockBlacklist = new LinkedHashSet<>(); // extra block ids, e.g. "minecraft:bedrock"

    // Block filter (whitelist): when enabled and non-empty, ONLY these block ids are mined.
    private static boolean blockFilterEnabled = false;
    private static final Set<String> blockWhitelist = new LinkedHashSet<>();

    // Server-safe: disable detectable techniques (silent-rotation bridge, packet bursts)
    private static boolean serverSafe = false;

    // Render the outline of blocks that will be mined
    private static boolean previewOverlay = false;

    // Lava guard: while assist mining, suspend mining to cap a nearby lava SOURCE block so you
    // don't dig yourself into a burn. Off by default; radius is its own scan range (in blocks).
    private static boolean lavaGuard = false;
    private static Integer lavaGuardRadius = 4;

    // Stats HUD: top-right readout of mode / state / held-tool durability / session blocks mined.
    private static boolean hudStats = false;

    // Auto-Clear (Baritone-driven): persisted OPTIONS for driving an installed Baritone pathfinder
    // to clear the whitelist. Engaged/disengaged is runtime state in AutoClearHandler, not here.
    private static boolean autoClearStopLowHealth = true;
    private static Integer autoClearHealthThreshold = 6;   // 0-20 half-heart scale; 6 = 3 hearts
    private static boolean autoClearStopInventoryFull = true;
    private static boolean autoClearStopNoTargets = true;
    private static Integer autoClearQuantity = 0;          // 0 = unlimited
    private static boolean autoClearExplore = false;       // maps to Baritone exploreForBlocks

    // Auto-Repair: armed/disarmed is persisted here (like lavaGuard); whether a repair session is
    // actively running is runtime state in AutoRepairHandler.
    private static boolean autoRepairEnabled = false;
    private static Integer autoRepairThresholdPct = 25;    // engage when a Mending tool drops below this %
    private static Integer autoRepairTargetPct = 100;      // repair each tool up to this %
    private static Integer autoRepairHealthFloor = 8;      // bail out at/below this health (0-20 scale)
    private static Integer autoRepairNoTargetSeconds = 10; // bail out after this long with no silverfish
    private static boolean autoRepairPreferNonMending = true; // avoid a Mending weapon stealing XP orbs
    private static boolean autoRepairAvoidSweep = true;      // never pick a sword: sweep hits bystanders

    // Strip mining. Engaged/disengaged is runtime state in StripMineHandler, not here.
    private static Integer stripCorridorLength = 0;      // 0 = unlimited
    private static Integer stripBranchSpacing = 3;
    private static Integer stripBranchLength = 12;       // 0 = corridor only
    private static Integer stripTorchInterval = 8;       // 0 = no torches
    private static Integer stripHealthFloor = 10;
    private static Integer stripMobRadius = 8;           // 0 = don't stop for mobs
    private static boolean stripStopInventoryFull = true;

    // Region Clear. Guards are shared with Auto-Clear; engaged state lives in RegionClearHandler.
    private static boolean regionClearCleanup = true;    // remove Baritone's scaffolding afterwards

    // Survive tab: eating and defence during automation (see RunSustain).
    private static boolean autoEat = true;
    private static Integer autoEatHunger = 14;
    private static boolean runDefense = true;
    private static Integer runDefenseRadius = 6;

    // delayTicks getter/setter
    public static Integer getDelayTicks() {
        return delayTicks;
    }

    public static void setDelayTicks(Integer delayTicks) {
        if (delayTicks != null) {
            Common.delayTicks = Math.max(MIN_DELAY_TICKS, Math.min(MAX_DELAY_TICKS, delayTicks));
        }
    }

    // reach getter/setter
    public static Integer getReach() {
        return reach;
    }

    public static void setReach(Integer reach) {
        if (reach != null) {
            Common.reach = Math.max(MIN_REACH, Math.min(MAX_REACH, reach));
        }
    }

    // excavationMode getter/setter
    public static Integer getExcavationMode() {
        return excavationMode;
    }

    public static void setExcavationMode(Integer excavationMode) {
        if (excavationMode != null) {
            Common.excavationMode = Math.max(MIN_EXCAVATION_MODE, Math.min(MAX_EXCAVATION_MODE, excavationMode));
        }
    }

    // tunnel3x3 getter/setter
    public static boolean isTunnel3x3() {
        return tunnel3x3;
    }

    public static void setTunnel3x3(boolean tunnel3x3) {
        Common.tunnel3x3 = tunnel3x3;
    }

    // autoToolSwitch getter/setter
    public static boolean isAutoToolSwitch() {
        return autoToolSwitch;
    }

    public static void setAutoToolSwitch(boolean autoToolSwitch) {
        Common.autoToolSwitch = autoToolSwitch;
    }

    // fastInstantBreak getter/setter
    public static boolean isFastInstantBreak() {
        return fastInstantBreak;
    }

    public static void setFastInstantBreak(boolean fastInstantBreak) {
        Common.fastInstantBreak = fastInstantBreak;
    }

    // autoBridge getter/setter
    public static boolean isAutoBridge() {
        return autoBridge;
    }

    public static void setAutoBridge(boolean autoBridge) {
        Common.autoBridge = autoBridge;
    }

    // durabilityThreshold getter/setter
    public static Integer getDurabilityThreshold() {
        return durabilityThreshold;
    }

    public static void setDurabilityThreshold(Integer durabilityThreshold) {
        if (durabilityThreshold != null) {
            Common.durabilityThreshold = Math.max(MIN_DURABILITY, Math.min(MAX_DURABILITY, durabilityThreshold));
        }
    }

    // protectEnchanted getter/setter
    public static boolean isProtectEnchanted() {
        return protectEnchanted;
    }

    public static void setProtectEnchanted(boolean protectEnchanted) {
        Common.protectEnchanted = protectEnchanted;
    }

    // restockTools getter/setter
    public static boolean isRestockTools() {
        return restockTools;
    }

    public static void setRestockTools(boolean restockTools) {
        Common.restockTools = restockTools;
    }

    // restockBlocks getter/setter
    public static boolean isRestockBlocks() {
        return restockBlocks;
    }

    public static void setRestockBlocks(boolean restockBlocks) {
        Common.restockBlocks = restockBlocks;
    }

    // protectBlockEntities getter/setter
    public static boolean isProtectBlockEntities() {
        return protectBlockEntities;
    }

    public static void setProtectBlockEntities(boolean protectBlockEntities) {
        Common.protectBlockEntities = protectBlockEntities;
    }

    // blockBlacklist accessors
    public static Set<String> getBlockBlacklist() {
        return blockBlacklist;
    }

    public static void setBlockBlacklist(java.util.Collection<String> ids) {
        blockBlacklist.clear();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    blockBlacklist.add(id.trim());
                }
            }
        }
    }

    // blockFilterEnabled getter/setter
    public static boolean isBlockFilterEnabled() {
        return blockFilterEnabled;
    }

    public static void setBlockFilterEnabled(boolean blockFilterEnabled) {
        Common.blockFilterEnabled = blockFilterEnabled;
    }

    // blockWhitelist accessors
    public static Set<String> getBlockWhitelist() {
        return blockWhitelist;
    }

    public static void setBlockWhitelist(java.util.Collection<String> ids) {
        blockWhitelist.clear();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    blockWhitelist.add(id.trim());
                }
            }
        }
    }

    // serverSafe getter/setter
    public static boolean isServerSafe() {
        return serverSafe;
    }

    public static void setServerSafe(boolean serverSafe) {
        Common.serverSafe = serverSafe;
    }

    // previewOverlay getter/setter
    public static boolean isPreviewOverlay() {
        return previewOverlay;
    }

    public static void setPreviewOverlay(boolean previewOverlay) {
        Common.previewOverlay = previewOverlay;
    }

    // lavaGuard getter/setter
    public static boolean isLavaGuard() {
        return lavaGuard;
    }

    public static void setLavaGuard(boolean lavaGuard) {
        Common.lavaGuard = lavaGuard;
    }

    // lavaGuardRadius getter/setter
    public static Integer getLavaGuardRadius() {
        return lavaGuardRadius;
    }

    public static void setLavaGuardRadius(Integer lavaGuardRadius) {
        if (lavaGuardRadius != null) {
            Common.lavaGuardRadius = Math.max(MIN_LAVA_GUARD_RADIUS,
                    Math.min(MAX_LAVA_GUARD_RADIUS, lavaGuardRadius));
        }
    }

    // hudStats getter/setter
    public static boolean isHudStats() {
        return hudStats;
    }

    public static void setHudStats(boolean hudStats) {
        Common.hudStats = hudStats;
    }

    // autoClearStopLowHealth getter/setter
    public static boolean isAutoClearStopLowHealth() {
        return autoClearStopLowHealth;
    }

    public static void setAutoClearStopLowHealth(boolean v) {
        Common.autoClearStopLowHealth = v;
    }

    // autoClearHealthThreshold getter/setter
    public static Integer getAutoClearHealthThreshold() {
        return autoClearHealthThreshold;
    }

    public static void setAutoClearHealthThreshold(Integer v) {
        if (v != null) {
            Common.autoClearHealthThreshold = Math.max(MIN_AUTOCLEAR_HEALTH, Math.min(MAX_AUTOCLEAR_HEALTH, v));
        }
    }

    // autoClearStopInventoryFull getter/setter
    public static boolean isAutoClearStopInventoryFull() {
        return autoClearStopInventoryFull;
    }

    public static void setAutoClearStopInventoryFull(boolean v) {
        Common.autoClearStopInventoryFull = v;
    }

    // autoClearStopNoTargets getter/setter
    public static boolean isAutoClearStopNoTargets() {
        return autoClearStopNoTargets;
    }

    public static void setAutoClearStopNoTargets(boolean v) {
        Common.autoClearStopNoTargets = v;
    }

    // autoClearQuantity getter/setter
    public static Integer getAutoClearQuantity() {
        return autoClearQuantity;
    }

    public static void setAutoClearQuantity(Integer v) {
        if (v != null) {
            Common.autoClearQuantity = Math.max(MIN_AUTOCLEAR_QUANTITY, Math.min(MAX_AUTOCLEAR_QUANTITY, v));
        }
    }

    // autoClearExplore getter/setter
    public static boolean isAutoClearExplore() {
        return autoClearExplore;
    }

    public static void setAutoClearExplore(boolean v) {
        Common.autoClearExplore = v;
    }

    // autoRepairEnabled getter/setter
    public static boolean isAutoRepairEnabled() {
        return autoRepairEnabled;
    }

    public static void setAutoRepairEnabled(boolean v) {
        Common.autoRepairEnabled = v;
    }

    // autoRepairThresholdPct getter/setter
    public static Integer getAutoRepairThresholdPct() {
        return autoRepairThresholdPct;
    }

    public static void setAutoRepairThresholdPct(Integer v) {
        if (v != null) {
            Common.autoRepairThresholdPct = Math.max(MIN_AUTOREPAIR_PCT, Math.min(MAX_AUTOREPAIR_PCT, v));
        }
    }

    // autoRepairTargetPct getter/setter
    public static Integer getAutoRepairTargetPct() {
        return autoRepairTargetPct;
    }

    public static void setAutoRepairTargetPct(Integer v) {
        if (v != null) {
            Common.autoRepairTargetPct =
                    Math.max(MIN_AUTOREPAIR_TARGET_PCT, Math.min(MAX_AUTOREPAIR_TARGET_PCT, v));
        }
    }

    // autoRepairHealthFloor getter/setter
    public static Integer getAutoRepairHealthFloor() {
        return autoRepairHealthFloor;
    }

    public static void setAutoRepairHealthFloor(Integer v) {
        if (v != null) {
            Common.autoRepairHealthFloor =
                    Math.max(MIN_AUTOREPAIR_HEALTH, Math.min(MAX_AUTOREPAIR_HEALTH, v));
        }
    }

    // autoRepairNoTargetSeconds getter/setter
    public static Integer getAutoRepairNoTargetSeconds() {
        return autoRepairNoTargetSeconds;
    }

    public static void setAutoRepairNoTargetSeconds(Integer v) {
        if (v != null) {
            Common.autoRepairNoTargetSeconds =
                    Math.max(MIN_AUTOREPAIR_TIMEOUT, Math.min(MAX_AUTOREPAIR_TIMEOUT, v));
        }
    }

    // autoRepairPreferNonMending getter/setter
    public static boolean isAutoRepairPreferNonMending() {
        return autoRepairPreferNonMending;
    }

    public static void setAutoRepairPreferNonMending(boolean v) {
        Common.autoRepairPreferNonMending = v;
    }

    // autoRepairAvoidSweep getter/setter
    public static boolean isAutoRepairAvoidSweep() {
        return autoRepairAvoidSweep;
    }

    public static void setAutoRepairAvoidSweep(boolean v) {
        Common.autoRepairAvoidSweep = v;
    }

    // stripCorridorLength getter/setter
    public static Integer getStripCorridorLength() {
        return stripCorridorLength;
    }

    public static void setStripCorridorLength(Integer v) {
        if (v != null) {
            Common.stripCorridorLength = Math.max(MIN_STRIP_LENGTH, Math.min(MAX_STRIP_LENGTH, v));
        }
    }

    // stripBranchSpacing getter/setter
    public static Integer getStripBranchSpacing() {
        return stripBranchSpacing;
    }

    public static void setStripBranchSpacing(Integer v) {
        if (v != null) {
            Common.stripBranchSpacing = Math.max(MIN_STRIP_SPACING, Math.min(MAX_STRIP_SPACING, v));
        }
    }

    // stripBranchLength getter/setter
    public static Integer getStripBranchLength() {
        return stripBranchLength;
    }

    public static void setStripBranchLength(Integer v) {
        if (v != null) {
            Common.stripBranchLength = Math.max(MIN_STRIP_BRANCH, Math.min(MAX_STRIP_BRANCH, v));
        }
    }

    // stripTorchInterval getter/setter
    public static Integer getStripTorchInterval() {
        return stripTorchInterval;
    }

    public static void setStripTorchInterval(Integer v) {
        if (v != null) {
            Common.stripTorchInterval = Math.max(MIN_STRIP_TORCH, Math.min(MAX_STRIP_TORCH, v));
        }
    }

    // stripHealthFloor getter/setter
    public static Integer getStripHealthFloor() {
        return stripHealthFloor;
    }

    public static void setStripHealthFloor(Integer v) {
        if (v != null) {
            Common.stripHealthFloor = Math.max(MIN_STRIP_HEALTH, Math.min(MAX_STRIP_HEALTH, v));
        }
    }

    // stripMobRadius getter/setter
    public static Integer getStripMobRadius() {
        return stripMobRadius;
    }

    public static void setStripMobRadius(Integer v) {
        if (v != null) {
            Common.stripMobRadius = Math.max(MIN_STRIP_MOB_RADIUS, Math.min(MAX_STRIP_MOB_RADIUS, v));
        }
    }

    // stripStopInventoryFull getter/setter
    public static boolean isStripStopInventoryFull() {
        return stripStopInventoryFull;
    }

    public static void setStripStopInventoryFull(boolean v) {
        Common.stripStopInventoryFull = v;
    }

    // regionClearCleanup getter/setter
    public static boolean isRegionClearCleanup() {
        return regionClearCleanup;
    }

    public static void setRegionClearCleanup(boolean v) {
        Common.regionClearCleanup = v;
    }

    // autoEat getter/setter
    public static boolean isAutoEat() {
        return autoEat;
    }

    public static void setAutoEat(boolean v) {
        Common.autoEat = v;
    }

    // autoEatHunger getter/setter
    public static Integer getAutoEatHunger() {
        return autoEatHunger;
    }

    public static void setAutoEatHunger(Integer v) {
        if (v != null) {
            Common.autoEatHunger = Math.max(MIN_AUTOEAT_HUNGER, Math.min(MAX_AUTOEAT_HUNGER, v));
        }
    }

    // runDefense getter/setter
    public static boolean isRunDefense() {
        return runDefense;
    }

    public static void setRunDefense(boolean v) {
        Common.runDefense = v;
    }

    // runDefenseRadius getter/setter
    public static Integer getRunDefenseRadius() {
        return runDefenseRadius;
    }

    public static void setRunDefenseRadius(Integer v) {
        if (v != null) {
            Common.runDefenseRadius = Math.max(MIN_DEFENSE_RADIUS, Math.min(MAX_DEFENSE_RADIUS, v));
        }
    }
}
