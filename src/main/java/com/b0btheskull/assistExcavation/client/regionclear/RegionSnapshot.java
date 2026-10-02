package com.b0btheskull.assistExcavation.client.regionclear;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneRegion.ClearMask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * What a Region Clear run knows about its area: the selection box, the block types it may clear,
 * and — learned while the run goes — which blocks were placed as scaffolding and which of those the
 * player stood on.
 *
 * <p>Nothing is scanned up front, so the box can be any size. Scaffolding is recognised as it
 * appears instead: each tick the blocks within {@link #WATCH_RADIUS} of the player are compared with
 * the tick before, and a spot that was air and now holds a scaffold item is recorded as placed.
 * Baritone only places within reach of the player, so every placement happens inside that window.
 *
 * <p>Baritone's path thread and the {@link RegionScanner} worker call into this concurrently with
 * the client thread, so the placed set is concurrent and everything else they read is fixed when
 * the run starts. The stood-on and nearby-air sets are touched only by the client thread.
 */
@Environment(EnvType.CLIENT)
final class RegionSnapshot {
    /** Blocks around the player watched for new scaffolding: Baritone's reach, plus a tick of movement. */
    static final int WATCH_RADIUS = 6;

    private final List<BoundingBox> boxes;
    private final BoundingBox bounds;
    private final Set<Block> targets;
    private final Set<Block> blacklist;
    private final boolean protectBlockEntities;
    private final Set<Item> scaffoldItems;
    private final Predicate<BlockState> maybeTarget;

    private final Set<Long> placed = ConcurrentHashMap.newKeySet();
    private final LongOpenHashSet stoodOn = new LongOpenHashSet();
    private LongOpenHashSet airNearby = new LongOpenHashSet();
    private LongOpenHashSet airScratch = new LongOpenHashSet();

    /** One cleanup build: its extent, its mask, and how many scaffold blocks it covers. */
    record Cleanup(BoundingBox bounds, ClearMask mask, int pieces) {
    }

    RegionSnapshot(List<BoundingBox> boxes, Collection<String> whitelistIds, Collection<String> blacklistIds,
                   boolean protectBlockEntities, Collection<Item> scaffoldItems) {
        this.boxes = List.copyOf(boxes);
        this.bounds = BoundingBox.encapsulatingBoxes(boxes).orElseThrow();
        this.targets = resolveBlocks(whitelistIds);
        this.blacklist = resolveBlocks(blacklistIds);
        this.protectBlockEntities = protectBlockEntities;
        this.scaffoldItems = Set.copyOf(scaffoldItems);
        this.maybeTarget = state -> targets.contains(state.getBlock());
    }

    private static Set<Block> resolveBlocks(Collection<String> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        Set<Block> out = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (ids.contains(BuiltInRegistries.BLOCK.getKey(block).toString())) {
                out.add(block);
            }
        }
        return Set.copyOf(out);
    }

    /** The selection box. */
    BoundingBox bounds() {
        return bounds;
    }

    /**
     * Whether the clearing pass should break this block. Never one recorded as placed during the run:
     * that is scaffolding, even when it happens to be a whitelisted type, and clearing it would have
     * the builder undo its own pillars.
     */
    boolean isTarget(int x, int y, int z, BlockState state) {
        Block block = state.getBlock();
        if (state.isAir() || block instanceof LiquidBlock || !targets.contains(block) || !inBoxes(x, y, z)) {
            return false;
        }
        if (!placed.isEmpty() && placed.contains(BlockPos.asLong(x, y, z))) {
            return false;
        }
        if (protectBlockEntities && state.hasBlockEntity()) {
            return false;
        }
        return !blacklist.contains(block);
    }

    /**
     * The targets in one loaded chunk column of the box, as a piece trimmed to the heights they
     * occupy, or null when it has none. Sections whose palette can't hold a target are skipped
     * without reading a block. Safe to call from the scanner thread.
     */
    RegionScanner.Piece scanColumn(ClientLevel level, LevelChunk chunk, int cx, int cz) {
        int minSy = Math.max(SectionPos.blockToSectionCoord(bounds.minY()), level.getMinSectionY());
        int maxSy = Math.min(SectionPos.blockToSectionCoord(bounds.maxY()), level.getMaxSectionY());
        LevelChunkSection[] sections = chunk.getSections();
        int baseX = SectionPos.sectionToBlockCoord(cx);
        int baseZ = SectionPos.sectionToBlockCoord(cz);

        int count = 0;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int sy = minSy; sy <= maxSy; sy++) {
            int index = level.getSectionIndexFromSectionY(sy);
            if (index < 0 || index >= sections.length) {
                continue;
            }
            LevelChunkSection section = sections[index];
            if (section.hasOnlyAir() || !section.maybeHas(maybeTarget)) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(sy);
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        int y = baseY + ly;
                        if (isTarget(baseX + lx, y, baseZ + lz, section.getBlockState(lx, ly, lz))) {
                            count++;
                            minY = Math.min(minY, y);
                            maxY = Math.max(maxY, y);
                        }
                    }
                }
            }
        }
        return count == 0 ? null : new RegionScanner.Piece(cx, cz, minY, maxY, count);
    }

    /**
     * Watch the player's surroundings for one tick: record scaffold that appeared where there was air
     * last tick, and the block under the player's feet.
     */
    void observe(LocalPlayer player, ClientLevel level) {
        LongOpenHashSet air = airScratch;
        air.clear();
        BlockPos feet = player.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dy = -WATCH_RADIUS; dy <= WATCH_RADIUS; dy++) {
            for (int dz = -WATCH_RADIUS; dz <= WATCH_RADIUS; dz++) {
                for (int dx = -WATCH_RADIUS; dx <= WATCH_RADIUS; dx++) {
                    p.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz);
                    if (!level.isLoaded(p)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(p);
                    long key = p.asLong();
                    if (state.isAir()) {
                        air.add(key);
                    } else if (airNearby.contains(key) && isScaffold(state)) {
                        placed.add(key);
                    }
                }
            }
        }
        airScratch = airNearby;
        airNearby = air;

        if (player.onGround()) {
            stoodOn.add(player.getOnPos().asLong());
        }
    }

    /**
     * Cleanup builds for the scaffolding still standing — blocks placed during the run, of a scaffold
     * item, that the player stood on — one per chunk column, nearest to {@code from} first. The
     * stood-on rule keeps cleanup off blocks other players placed nearby in the meantime.
     */
    List<Cleanup> planCleanup(ClientLevel level, BlockPos from) {
        Map<Long, List<BlockPos>> byColumn = new HashMap<>();
        for (long packed : stoodOn) {
            if (!placed.contains(packed)) {
                continue;
            }
            BlockPos pos = BlockPos.of(packed);
            if (level.isLoaded(pos) && isScaffold(level.getBlockState(pos))) {
                byColumn.computeIfAbsent(ChunkPos.pack(pos), k -> new ArrayList<>()).add(pos);
            }
        }
        List<Cleanup> out = new ArrayList<>();
        for (List<BlockPos> group : byColumn.values()) {
            Set<Long> keys = new HashSet<>();
            for (BlockPos pos : group) {
                keys.add(pos.asLong());
            }
            Set<Long> frozen = Set.copyOf(keys);
            ClearMask mask = (x, y, z, state) -> frozen.contains(BlockPos.asLong(x, y, z)) && isScaffold(state);
            out.add(new Cleanup(BoundingBox.encapsulatingPositions(group).orElseThrow(), mask, group.size()));
        }
        out.sort(Comparator.comparingDouble(c -> distanceSq(c.bounds(), from)));
        return out;
    }

    private static double distanceSq(BoundingBox box, BlockPos from) {
        double dx = (box.minX() + box.maxX()) / 2.0 - from.getX();
        double dy = (box.minY() + box.maxY()) / 2.0 - from.getY();
        double dz = (box.minZ() + box.maxZ()) / 2.0 - from.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private boolean isScaffold(BlockState state) {
        return !state.isAir() && scaffoldItems.contains(state.getBlock().asItem());
    }

    private boolean inBoxes(int x, int y, int z) {
        for (BoundingBox box : boxes) {
            if (box.isInside(x, y, z)) {
                return true;
            }
        }
        return false;
    }
}
