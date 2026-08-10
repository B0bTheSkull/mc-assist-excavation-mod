package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Walking and facing for a strip-mine run.
 *
 * <p>Movement is the ordinary movement key held down — collision, step-up, falling and physics are
 * all vanilla. Nothing here teleports the player or synthesises position packets; if the player
 * cannot walk somewhere, the run stalls and {@link #isStuck} reports it rather than forcing through.
 *
 * <p>Facing is snapped to the pattern's cardinal heading, since the excavator mines a tunnel along
 * the look direction and a drifting yaw would bend the corridor.
 */
@Environment(EnvType.CLIENT)
public final class MovementDriver {
    private static final Minecraft client = Minecraft.getInstance();

    /** Ticks without changing block position before the run is considered stuck. */
    private static final int STUCK_TIMEOUT_TICKS = 100; // 5 seconds

    private static BlockPos lastPos = null;
    private static int stallTicks = 0;

    private MovementDriver() {
    }

    /** Point the player along {@code heading}, level. Snapped, because the corridor must stay straight. */
    public static void face(LocalPlayer player, Direction heading) {
        player.setYRot(heading.toYRot());
        player.setXRot(0.0f);
    }

    /** Hold the forward key for this tick. Must be called every tick the run wants to move. */
    public static void walkForward() {
        client.options.keyUp.setDown(true);
    }

    /** Release every key this driver touches. Always called when a run ends, for any reason. */
    public static void release() {
        client.options.keyUp.setDown(false);
        client.options.keyJump.setDown(false);
        lastPos = null;
        stallTicks = 0;
    }

    /** Hold jump for this tick, to climb a one-block step the walk alone can't clear. */
    public static void jump() {
        client.options.keyJump.setDown(true);
    }

    /**
     * Track forward progress. Returns true when the player's block position changed this tick,
     * which the caller uses to advance the pattern exactly once per block walked.
     */
    public static boolean pollProgress(LocalPlayer player) {
        BlockPos now = player.blockPosition();
        if (lastPos == null) {
            lastPos = now;
            stallTicks = 0;
            return false;
        }
        if (!now.equals(lastPos)) {
            lastPos = now;
            stallTicks = 0;
            return true;
        }
        stallTicks++;
        return false;
    }

    /**
     * Whether the run has made no progress long enough to call it stuck. Covers bedrock, an
     * unbreakable block, being pushed by water, and a step-up the player can't make.
     */
    public static boolean isStuck() {
        return stallTicks >= STUCK_TIMEOUT_TICKS;
    }

    /** How long the run has been stalled, for the HUD and stop messages. */
    public static int stallTicks() {
        return stallTicks;
    }

    /** Reset progress tracking without releasing keys — used when the pattern changes leg. */
    public static void resetProgress() {
        lastPos = null;
        stallTicks = 0;
    }
}
