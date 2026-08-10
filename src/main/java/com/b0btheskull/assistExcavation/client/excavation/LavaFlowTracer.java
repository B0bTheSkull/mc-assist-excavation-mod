package com.b0btheskull.assistExcavation.client.excavation;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import com.b0btheskull.assistExcavation.client.Common;

/**
 * Picks the block position the lava guard should cap.
 *
 * <p>The old behaviour only recognised lava <em>sources</em>, so a stream pouring in from a source
 * ten blocks up — outside the server's placement reach — could not be stopped at all. Flowing lava
 * is replaceable exactly like a source, so capping the stream works just as well and needs only a
 * reachable point on it.
 *
 * <p>Given a reachable piece of lava, this walks <em>upstream</em> (up first, then toward lower
 * fluid levels, which run closer to the source) as far as reach allows, so the plug lands above
 * the player rather than beside their feet and the lava already in flight simply drains away.
 */
@Environment(EnvType.CLIENT)
public final class LavaFlowTracer {

    /** How far upstream to walk before settling for the best position found so far. */
    private static final int MAX_TRACE_STEPS = 12;

    private LavaFlowTracer() {
    }

    /**
     * The best lava position to cap, or null when there is nothing reachable to do.
     *
     * @param detectRadius configured scan radius; the effective volume is the smaller of this
     *                     and {@code serverReach}, since an unplaceable target is no use
     * @param serverReach  hard placement limit — the returned position is always within it
     */
    public static BlockPos findPlugTarget(LocalPlayer player, ClientLevel level,
                                          int detectRadius, double serverReach) {
        BlockPos seed = findNearestLava(player, level, detectRadius, serverReach);
        if (seed == null) {
            return null;
        }
        return traceUpstream(player, level, seed, serverReach);
    }

    /**
     * Nearest reachable lava block — source or flowing. Sources win ties at equal distance because
     * capping one is a permanent fix, while a stream can be refilled from above.
     */
    private static BlockPos findNearestLava(LocalPlayer player, ClientLevel level,
                                            int radius, double serverReach) {
        Vec3 eye = player.getEyePosition();
        BlockPos origin = player.blockPosition();
        double radiusSq = (double) radius * radius;
        double reachSq = serverReach * serverReach;

        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        boolean bestIsSource = false;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);

                    double cx = cursor.getX() + 0.5 - eye.x;
                    double cy = cursor.getY() + 0.5 - eye.y;
                    double cz = cursor.getZ() + 0.5 - eye.z;
                    double distSq = cx * cx + cy * cy + cz * cz;
                    // Placement is hard-bounded by the server's interaction range, however far the
                    // detection radius reaches.
                    if (distSq > radiusSq || distSq > reachSq) {
                        continue;
                    }

                    FluidState fluid = level.getBlockState(cursor).getFluidState();
                    if (fluid.isEmpty() || !fluid.is(FluidTags.LAVA)) {
                        continue;
                    }
                    boolean isSource = fluid.isSource();
                    // Prefer a source over flowing lava at the same distance; otherwise nearest.
                    if (distSq < bestDistSq || (isSource && !bestIsSource && distSq == bestDistSq)) {
                        best = cursor.immutable();
                        bestDistSq = distSq;
                        bestIsSource = isSource;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Walk from {@code seed} toward the origin of the flow, returning the furthest-upstream lava
     * position still within reach. Stops early at a source — there is nothing above one worth
     * capping. Prefers a position outside the miner's active excavation region so the plug isn't
     * sitting in the middle of the volume being dug.
     */
    private static BlockPos traceUpstream(LocalPlayer player, ClientLevel level,
                                          BlockPos seed, double serverReach) {
        Vec3 eye = player.getEyePosition();
        double reachSq = serverReach * serverReach;

        BlockPos current = seed;
        BlockPos best = seed;
        boolean bestOutside = isOutsideMiningRegion(player, seed);

        for (int step = 0; step < MAX_TRACE_STEPS; step++) {
            FluidState fluid = level.getBlockState(current).getFluidState();
            if (fluid.isSource()) {
                return current; // the origin itself; capping here ends the whole stream
            }
            BlockPos next = upstreamNeighbour(level, current);
            if (next == null || !withinReach(eye, next, reachSq)) {
                break; // out of reach, or the trail runs cold
            }
            current = next;
            boolean outside = isOutsideMiningRegion(player, current);
            // Further upstream is better; an outside-the-dig position beats an inside one.
            if (outside || !bestOutside) {
                best = current;
                bestOutside = outside;
            }
        }
        return best;
    }

    /**
     * The neighbouring lava block closer to the source: straight up first (falling lava always
     * comes from above), then whichever horizontal neighbour has a lower fluid level, since level
     * decreases with distance travelled from the source.
     */
    private static BlockPos upstreamNeighbour(ClientLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        FluidState aboveFluid = level.getBlockState(above).getFluidState();
        if (!aboveFluid.isEmpty() && aboveFluid.is(FluidTags.LAVA)) {
            return above;
        }

        int currentLevel = level.getBlockState(pos).getFluidState().getAmount();
        BlockPos best = null;
        int bestLevel = currentLevel;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(dir);
            FluidState fluid = level.getBlockState(side).getFluidState();
            if (fluid.isEmpty() || !fluid.is(FluidTags.LAVA)) {
                continue;
            }
            if (fluid.isSource()) {
                return side;
            }
            // Higher amount = closer to the source (level 8 is a full source, 1 is the thin edge).
            if (fluid.getAmount() > bestLevel) {
                bestLevel = fluid.getAmount();
                best = side;
            }
        }
        return best;
    }

    /** Whether a position lies outside the volume the reach-based miner is currently working. */
    private static boolean isOutsideMiningRegion(LocalPlayer player, BlockPos pos) {
        int reach = Common.getReach();
        BlockPos origin = player.blockPosition();
        return Math.abs(pos.getX() - origin.getX()) > reach
                || Math.abs(pos.getY() - origin.getY()) > reach
                || Math.abs(pos.getZ() - origin.getZ()) > reach;
    }

    private static boolean withinReach(Vec3 eye, BlockPos pos, double reachSq) {
        double dx = pos.getX() + 0.5 - eye.x;
        double dy = pos.getY() + 0.5 - eye.y;
        double dz = pos.getZ() + 0.5 - eye.z;
        return dx * dx + dy * dy + dz * dz <= reachSq;
    }
}
