package com.b0btheskull.assistExcavation.client.excavation;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Remembers the block positions this mod placed (lava-guard caps, auto-bridge blocks) so the
 * excavator never mines its own placements. Without this, capping a lava source and then mining the
 * fresh cap on the next tick produces an endless place&rarr;mine&rarr;place churn that also burns
 * through the player's blocks.
 *
 * Entries are pruned once they leave the server interaction range: an out-of-reach block can't be
 * mined anyway, so it no longer needs protection, and this bounds the set to roughly the reach
 * volume without needing a tick clock. The whole set is cleared on a world change.
 */
@Environment(EnvType.CLIENT)
public final class PlacedBlockRegistry {
    private static final Set<BlockPos> placed = new HashSet<>();
    /**
     * Positions that must stay protected even after leaving reach — lava plugs. Walking away from
     * a plug and back would otherwise let the miner break it and re-open the stream overhead.
     * Insertion-ordered and size-capped so it can't grow without bound over a long session.
     */
    private static final Set<BlockPos> permanent = new LinkedHashSet<>();
    private static final int MAX_PERMANENT = 512;
    private static ClientLevel lastLevel = null;

    private PlacedBlockRegistry() {
    }

    /** Record a position the mod just placed a block at. */
    public static void record(BlockPos pos) {
        placed.add(pos.immutable());
    }

    /**
     * Record a position that must stay protected for the rest of the session (a lava plug).
     * Unlike {@link #record}, this survives {@link #prune}.
     */
    public static void recordPermanent(BlockPos pos) {
        BlockPos key = pos.immutable();
        permanent.remove(key); // re-inserting refreshes its position in the eviction order
        permanent.add(key);
        if (permanent.size() > MAX_PERMANENT) {
            Iterator<BlockPos> it = permanent.iterator();
            it.next();
            it.remove(); // evict the oldest plug; by now it is far behind the player
        }
    }

    /** Whether {@code pos} was placed by the mod and so must never be mined. */
    public static boolean isProtected(BlockPos pos) {
        return placed.contains(pos) || permanent.contains(pos);
    }

    /** Clear everything if the player has changed worlds since the last call. */
    public static void onLevelMaybeChanged(ClientLevel level) {
        if (level != lastLevel) {
            placed.clear();
            permanent.clear();
            lastLevel = level;
        }
    }

    /** Drop entries outside the player's server interaction range (they can't be mined anyway). */
    public static void prune(LocalPlayer player) {
        if (placed.isEmpty()) {
            return;
        }
        double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        double reachSq = reach * reach;
        double px = player.getX();
        double py = player.getY() + player.getEyeHeight();
        double pz = player.getZ();
        Iterator<BlockPos> it = placed.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            double dx = pos.getX() + 0.5 - px;
            double dy = pos.getY() + 0.5 - py;
            double dz = pos.getZ() + 0.5 - pz;
            if (dx * dx + dy * dy + dz * dz > reachSq) {
                it.remove();
            }
        }
    }
}
