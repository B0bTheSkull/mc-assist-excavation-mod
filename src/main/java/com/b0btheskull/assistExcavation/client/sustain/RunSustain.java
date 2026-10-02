package com.b0btheskull.assistExcavation.client.sustain;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge;
import com.b0btheskull.assistExcavation.client.autorepair.AutoRepairHandler;
import com.b0btheskull.assistExcavation.client.config.HotKey.AssistExcavationKeyBindings;
import com.b0btheskull.assistExcavation.client.regionclear.RegionClearHandler;
import com.b0btheskull.assistExcavation.client.stripmine.StripMineHandler;

/**
 * Keeps automation going through the two things that otherwise end it: hunger and mobs.
 *
 * <p>During a Baritone run (Region Clear or Auto-Clear), a hostile within the defence radius pauses
 * Baritone, gets fought off ({@link RunDefender}), and Baritone resumes. During any automation —
 * those two, the strip miner, or the assist miner — hunger at or below the threshold eats the best
 * safe food ({@link AutoEater}), pausing Baritone first if it is driving. Defence wins: a hostile in
 * reach interrupts a meal.
 *
 * <p>The strip miner keeps its own corridor defence and only borrows the eating. Auto-Repair owns
 * both hands, so nothing here runs during a repair session. While this is busy the other drivers
 * hold still ({@link #isBusy()}), and their idle and stuck timers don't mistake a paused Baritone
 * for a finished one.
 */
@Environment(EnvType.CLIENT)
public final class RunSustain {
    private static final Minecraft client = Minecraft.getInstance();

    /** Whether this class paused Baritone, and so owes it a resume. */
    private static boolean pausedBaritone = false;

    private RunSustain() {
    }

    /** Eating or fighting right now. Read by every driver, which stands aside while it's true. */
    public static boolean isBusy() {
        return AutoEater.isEating() || RunDefender.isFighting();
    }

    /** Per-tick driver. Registered on END_CLIENT_TICK FIRST, ahead of every other driver. */
    public static void tick() {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            stopAll(null);
            return;
        }
        boolean baritoneRun = AutoClearHandler.isEngaged() || RegionClearHandler.isEngaged();
        boolean automation = baritoneRun || StripMineHandler.isEngaged()
                || AssistExcavationKeyBindings.isExcavationEnabled();
        if (!automation || player.isDeadOrDying() || AutoRepairHandler.isEngaged()) {
            stopAll(player);
            return;
        }
        RunDefender.clockTick();
        boolean defend = baritoneRun && Common.isRunDefense();

        if (RunDefender.isFighting()) {
            if (!defend) {
                RunDefender.finish(player);
            } else if (RunDefender.tick(player)) {
                return;
            }
        }
        if (AutoEater.isEating()) {
            if ((defend && RunDefender.threatInReach(player)) || !Common.isAutoEat()) {
                AutoEater.finish(player); // a mob in reach beats finishing the meal
            } else if (AutoEater.tick(player)) {
                return;
            }
        }

        if (defend && RunDefender.begin(player)) {
            pauseBaritone();
            return;
        }
        if (Common.isAutoEat() && AutoEater.isHungry(player) && AutoEater.begin(player)) {
            if (baritoneRun) {
                pauseBaritone();
            }
            return;
        }
        resumeBaritone(baritoneRun);
    }

    private static void pauseBaritone() {
        if (!pausedBaritone) {
            BaritoneBridge.pause();
            pausedBaritone = true;
        }
    }

    /**
     * Give Baritone back if we paused it. When the run has already ended there is nothing to send:
     * the run's stop command cancels Baritone, which clears its pause flag too, and a stray "resume"
     * would only print "Not paused".
     */
    private static void resumeBaritone(boolean runStillGoing) {
        if (!pausedBaritone) {
            return;
        }
        pausedBaritone = false;
        if (runStillGoing) {
            BaritoneBridge.resume();
            overlay("message.assist-excavation.sustain.resumed");
        }
    }

    /** Automation ended or can't continue: stop eating/fighting and hand Baritone back if a run is still on. */
    private static void stopAll(LocalPlayer player) {
        AutoEater.finish(player);
        RunDefender.finish(player);
        resumeBaritone(AutoClearHandler.isEngaged() || RegionClearHandler.isEngaged());
    }

    private static void overlay(String key) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key));
        }
    }
}
