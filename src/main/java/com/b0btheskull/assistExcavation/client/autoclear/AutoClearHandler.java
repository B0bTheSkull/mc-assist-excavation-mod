package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.regionclear.RegionClearHandler;
import com.b0btheskull.assistExcavation.client.stripmine.StripMineHandler;
import com.b0btheskull.assistExcavation.client.sustain.RunSustain;

import java.util.ArrayList;
import java.util.List;

/**
 * Auto-Clear controller. Toggled by its keybind, it hands the Filter-tab whitelist to Baritone via
 * {@link BaritoneBridge} and runs a per-tick watchdog that stops the run when any enabled guard
 * trips (low health / damage, inventory full, no targets left, quantity reached). Engaged state is
 * runtime-only. While engaged the reach-based miner is suspended (see ExcavationHandler).
 */
@Environment(EnvType.CLIENT)
public final class AutoClearHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    // Ticks after engaging before we trust Baritone's "idle" signal (it needs time to spin up).
    private static final int STARTUP_GRACE_TICKS = 40;
    // Consecutive idle ticks (after grace) required before we call the run finished.
    private static final int IDLE_CONFIRM_TICKS = 20;
    // Same, when the bridge only has the coarse idle signal (an obfuscated Baritone build, where
    // "idle" is inferred from pathing progress). Mining a slow block between path segments reads as
    // idle on that signal, so we need a longer confirmation before calling the run done.
    private static final int IDLE_CONFIRM_TICKS_COARSE = 60;

    private static boolean engaged = false;
    private static int targetTypeCount = 0;    // how many block types this run targets (for the HUD)
    private static int graceTicks = 0;
    private static int idleTicks = 0;
    private static float lastHealth = 0f;

    private AutoClearHandler() {
    }

    /** Whether Auto-Clear is currently driving Baritone. Read by ExcavationHandler and StatsHud. */
    public static boolean isEngaged() {
        return engaged;
    }

    /** Number of block types the active run targets (0 when disengaged). For the HUD. */
    public static int targetTypeCount() {
        return targetTypeCount;
    }

    /** Toggle Auto-Clear on/off (called from the keybind). */
    public static void requestToggle() {
        if (engaged) {
            disengage("message.assist-excavation.autoclear.stopped.manual");
        } else {
            engage();
        }
    }

    private static void engage() {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        // Both drive the player; running them together makes them fight over movement.
        if (StripMineHandler.isEngaged()) {
            overlay("message.assist-excavation.autoclear.busy");
            return;
        }
        if (RegionClearHandler.isEngaged()) {
            overlay("message.assist-excavation.busy.regionclear");
            return;
        }
        if (!BaritoneBridge.isAvailable()) {
            overlay("message.assist-excavation.autoclear.no_baritone");
            return;
        }
        // Refuse up front rather than start Baritone only for the inventory guard to stop it on the
        // very first tick.
        if (Common.isAutoClearStopInventoryFull() && isInventoryFull(player)) {
            overlay("message.assist-excavation.autoclear.inventory_full");
            return;
        }
        List<String> ids = new ArrayList<>(Common.getBlockWhitelist());
        if (ids.isEmpty()) {
            overlay("message.assist-excavation.autoclear.no_blocks");
            return;
        }
        boolean started = BaritoneBridge.startMine(ids, Common.getAutoClearQuantity(), Common.isAutoClearExplore());
        if (!started) {
            overlay("message.assist-excavation.autoclear.no_baritone");
            return;
        }
        engaged = true;
        targetTypeCount = ids.size();
        graceTicks = STARTUP_GRACE_TICKS;
        idleTicks = 0;
        lastHealth = player.getHealth();
        overlayToggle(true);
        LOGGER.info("Auto-Clear engaged: mining {} block type(s) via Baritone", ids.size());
    }

    private static void disengage(String reasonKey) {
        BaritoneBridge.stop();
        engaged = false;
        targetTypeCount = 0;
        graceTicks = 0;
        idleTicks = 0;
        overlay(reasonKey);
        LOGGER.info("Auto-Clear disengaged: {}", reasonKey);
    }

    /** Per-tick watchdog. Registered on END_CLIENT_TICK BEFORE the excavation tick. */
    public static void tick() {
        if (!engaged) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            // Lost the world/player: drop out quietly (Baritone is gone with the world too).
            engaged = false;
            targetTypeCount = 0;
            return;
        }

        float health = player.getHealth();

        // Guard: low health / took damage.
        if (Common.isAutoClearStopLowHealth()) {
            // With run defence on, a hit is something to fight back against, not a reason to quit;
            // the health floor still ends the run.
            boolean tookDamage = health < lastHealth && !Common.isRunDefense();
            boolean belowFloor = health <= Common.getAutoClearHealthThreshold();
            if (tookDamage || belowFloor) {
                lastHealth = health;
                disengage("message.assist-excavation.autoclear.stopped.health");
                return;
            }
        }
        lastHealth = health;

        // Guard: inventory full (no empty slot in the 36-slot main inventory).
        if (Common.isAutoClearStopInventoryFull() && isInventoryFull(player)) {
            disengage("message.assist-excavation.autoclear.stopped.inventory");
            return;
        }

        // Eating or run defence has Baritone paused; a paused run isn't a finished one.
        if (RunSustain.isBusy()) {
            idleTicks = 0;
            return;
        }

        // Guard: no targets left / quantity reached — detected as Baritone going idle. Fires when
        // "stop on no targets" is on OR a quantity target is set (Baritone stops itself at N).
        if (graceTicks > 0) {
            graceTicks--;
            // Sample (and discard) the signal during grace: on an obfuscated build this is what lets
            // the bridge probe which IBaritoneProcess boolean is isActive(), while the mine is
            // definitely running and the answer is unambiguous.
            BaritoneBridge.isActive();
        } else if (Common.isAutoClearStopNoTargets() || Common.getAutoClearQuantity() > 0) {
            int confirmTicks = BaritoneBridge.idleSignalIsCoarse() ? IDLE_CONFIRM_TICKS_COARSE : IDLE_CONFIRM_TICKS;
            if (BaritoneBridge.isActive()) {
                idleTicks = 0;
            } else if (++idleTicks >= confirmTicks) {
                disengage("message.assist-excavation.autoclear.stopped.done");
            }
        }
    }

    /** True when every slot of the main inventory (0..35) holds an item. */
    private static boolean isInventoryFull(LocalPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (inv.getItem(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void overlay(String key) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key));
        }
    }

    private static void overlayToggle(boolean on) {
        if (client.player != null) {
            client.player.sendOverlayMessage(
                    Component.translatable("message.assist-excavation.autoclear.toggle",
                            Component.translatable(on ? "message.assist-excavation.enabled"
                                    : "message.assist-excavation.disabled")));
        }
    }
}
