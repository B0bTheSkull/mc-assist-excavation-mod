package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * The branch-mining schedule: a straight main corridor with ribs cut off it at a fixed spacing.
 *
 * <p>Deliberately pure — no world, player or client access — so the pattern can be reasoned about
 * and stepped through on its own terms. It knows only where the run started, which way it faces,
 * and how far it has come.
 *
 * <p>The heading is snapped to a cardinal direction once at engage time and never recomputed, which
 * is what keeps a corridor straight over thousands of blocks instead of drifting a degree at a time.
 */
@Environment(EnvType.CLIENT)
public final class MinePattern {

    /** Which leg of the pattern the run is on. */
    public enum Leg { CORRIDOR, RIB_OUT, RIB_BACK }

    private final BlockPos origin;
    private final Direction heading;
    private final int corridorLength;   // 0 = unlimited
    private final int branchSpacing;
    private final int branchLength;     // 0 = no ribs

    private Leg leg = Leg.CORRIDOR;
    private int corridorTravelled = 0;  // blocks advanced along the main corridor
    private int ribTravelled = 0;       // blocks advanced along the current rib
    private int ribsCut = 0;
    /** Which way the next rib turns; alternates so ribs fan out both sides. */
    private boolean ribToLeft = true;
    private Direction ribHeading = null;

    public MinePattern(BlockPos origin, Direction heading, int corridorLength,
                       int branchSpacing, int branchLength) {
        this.origin = origin.immutable();
        this.heading = heading;
        this.corridorLength = Math.max(0, corridorLength);
        this.branchSpacing = Math.max(1, branchSpacing);
        this.branchLength = Math.max(0, branchLength);
    }

    public Leg leg() {
        return leg;
    }

    public int corridorTravelled() {
        return corridorTravelled;
    }

    public int ribsCut() {
        return ribsCut;
    }

    /** The direction the player should currently be facing and walking. */
    public Direction currentHeading() {
        return switch (leg) {
            case CORRIDOR -> heading;
            case RIB_OUT -> ribHeading;
            case RIB_BACK -> ribHeading.getOpposite();
        };
    }

    /** Whether the corridor length budget has been spent (never true when unlimited). */
    public boolean corridorComplete() {
        return corridorLength > 0 && corridorTravelled >= corridorLength;
    }

    /**
     * Record one block of forward progress on the current leg and advance the schedule.
     * Call this exactly once per block actually walked.
     */
    public void advanced() {
        switch (leg) {
            case CORRIDOR -> {
                corridorTravelled++;
                if (ribDueHere()) {
                    startRib();
                }
            }
            case RIB_OUT -> {
                ribTravelled++;
                if (ribTravelled >= branchLength) {
                    leg = Leg.RIB_BACK;
                }
            }
            case RIB_BACK -> {
                ribTravelled--;
                if (ribTravelled <= 0) {
                    finishRib();
                }
            }
        }
    }

    /** A rib starts every {@code branchSpacing} blocks of corridor, when ribs are enabled. */
    private boolean ribDueHere() {
        return branchLength > 0 && corridorTravelled % branchSpacing == 0;
    }

    private void startRib() {
        ribHeading = ribToLeft ? heading.getCounterClockWise() : heading.getClockWise();
        ribToLeft = !ribToLeft;
        ribTravelled = 0;
        leg = Leg.RIB_OUT;
    }

    private void finishRib() {
        ribsCut++;
        ribTravelled = 0;
        ribHeading = null;
        leg = Leg.CORRIDOR;
    }

    /**
     * Where the player should be standing once the current leg's next step is complete. Used only
     * to detect arrival and stalls; movement itself is ordinary walking.
     */
    public BlockPos nextWaypoint(BlockPos from) {
        return from.relative(currentHeading());
    }

    /** Total blocks walked this run, for the HUD. */
    public int totalTravelled() {
        return corridorTravelled;
    }

    /** The run's starting position, for reporting how far the corridor has reached. */
    public BlockPos origin() {
        return origin;
    }
}
