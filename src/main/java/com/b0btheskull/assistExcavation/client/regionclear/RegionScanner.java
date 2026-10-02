package com.b0btheskull.assistExcavation.client.regionclear;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finds the work in a Region Clear box, off the client thread.
 *
 * <p>A box can be far bigger than Baritone's builder copes with in one go — it walks the whole
 * schematic volume on the client thread whenever it recalculates, so one huge build freezes the game.
 * So the box is worked one chunk column at a time. A scan looks at every loaded column the box
 * covers, skipping chunk sections whose palette can't hold a target, and reports each column that
 * still has targets as a {@link Piece} trimmed to the heights they occupy. It also names the nearest
 * part of the box that isn't loaded yet, so the run knows where to walk next.
 *
 * <p>Reads chunks from a worker thread, the way Baritone's own path thread does. A read that races a
 * chunk update can fail; the scan then reports failure and the caller simply scans again.
 */
@Environment(EnvType.CLIENT)
final class RegionScanner {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");

    /** No column: nothing unseen is left in the box. */
    static final long NONE = Long.MIN_VALUE;
    /** Columns around the player examined — a client never has chunks loaded further out. */
    private static final int SCAN_CHUNK_RADIUS = 40;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "assist-excavation-region-scan");
        t.setDaemon(true);
        return t;
    });

    /** One chunk column's worth of targets, trimmed to the heights they occupy. */
    record Piece(int chunkX, int chunkZ, int minY, int maxY, int count) {
        long column() {
            return ChunkPos.pack(chunkX, chunkZ);
        }

        /** This piece's build extent: the column's footprint inside the region, at the targets' heights. */
        BoundingBox box(BoundingBox region) {
            int x0 = SectionPos.sectionToBlockCoord(chunkX);
            int z0 = SectionPos.sectionToBlockCoord(chunkZ);
            return new BoundingBox(Math.max(region.minX(), x0), minY, Math.max(region.minZ(), z0),
                    Math.min(region.maxX(), x0 + 15), maxY, Math.min(region.maxZ(), z0 + 15));
        }

        double distanceSq(BlockPos from) {
            double dx = SectionPos.sectionToBlockCoord(chunkX) + 8 - from.getX();
            double dy = (minY + maxY) / 2.0 - from.getY();
            double dz = SectionPos.sectionToBlockCoord(chunkZ) + 8 - from.getZ();
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /**
     * What a scan found: loaded columns with targets, loaded columns without, and the nearest column
     * of the box that is neither loaded nor already dealt with ({@link #NONE} when there is none).
     */
    record Result(List<Piece> pieces, LongOpenHashSet emptyColumns, long nearestUnseen) {
        Piece find(long column) {
            for (Piece p : pieces) {
                if (p.column() == column) {
                    return p;
                }
            }
            return null;
        }
    }

    private RegionScanner() {
    }

    /**
     * Scan the box around {@code player} on the worker thread. {@code skip} holds columns already
     * dealt with, which are never reported as unseen; it is copied, so the caller may keep changing
     * it. Completes with null if the scan failed.
     */
    static CompletableFuture<Result> scan(ClientLevel level, RegionSnapshot snapshot, BlockPos player,
                                          LongOpenHashSet skip) {
        LongOpenHashSet skipCopy = skip.clone();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return run(level, snapshot, player, skipCopy);
            } catch (Throwable t) {
                LOGGER.debug("Region Clear scan failed; will retry", t);
                return null;
            }
        }, EXECUTOR);
    }

    private static Result run(ClientLevel level, RegionSnapshot snapshot, BlockPos player, LongOpenHashSet skip) {
        BoundingBox box = snapshot.bounds();
        int minCx = SectionPos.blockToSectionCoord(box.minX());
        int maxCx = SectionPos.blockToSectionCoord(box.maxX());
        int minCz = SectionPos.blockToSectionCoord(box.minZ());
        int maxCz = SectionPos.blockToSectionCoord(box.maxZ());
        int pcx = SectionPos.blockToSectionCoord(player.getX());
        int pcz = SectionPos.blockToSectionCoord(player.getZ());

        List<Piece> pieces = new ArrayList<>();
        LongOpenHashSet empty = new LongOpenHashSet();
        LongOpenHashSet loaded = new LongOpenHashSet();
        for (int cx = Math.max(minCx, pcx - SCAN_CHUNK_RADIUS); cx <= Math.min(maxCx, pcx + SCAN_CHUNK_RADIUS); cx++) {
            for (int cz = Math.max(minCz, pcz - SCAN_CHUNK_RADIUS); cz <= Math.min(maxCz, pcz + SCAN_CHUNK_RADIUS); cz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
                if (chunk == null) {
                    continue;
                }
                long column = ChunkPos.pack(cx, cz);
                loaded.add(column);
                Piece piece = snapshot.scanColumn(level, chunk, cx, cz);
                if (piece == null) {
                    empty.add(column);
                } else {
                    pieces.add(piece);
                }
            }
        }
        long unseen = nearestUnseen(minCx, maxCx, minCz, maxCz, pcx, pcz, skip, loaded);
        return new Result(List.copyOf(pieces), empty, unseen);
    }

    /**
     * The nearest column inside the box that isn't loaded and isn't in {@code skip}, searched in
     * rings outward from the player so the answer is found without enumerating the whole box.
     */
    private static long nearestUnseen(int minCx, int maxCx, int minCz, int maxCz, int pcx, int pcz,
                                      LongOpenHashSet skip, LongOpenHashSet loaded) {
        int maxRing = Math.max(Math.max(Math.abs(pcx - minCx), Math.abs(pcx - maxCx)),
                Math.max(Math.abs(pcz - minCz), Math.abs(pcz - maxCz)));
        for (int r = 0; r <= maxRing; r++) {
            long best = NONE;
            long bestDistance = Long.MAX_VALUE;
            for (int cx = Math.max(minCx, pcx - r); cx <= Math.min(maxCx, pcx + r); cx++) {
                // Inner columns of the ring only contribute its top and bottom rows.
                int step = (r == 0 || Math.abs(cx - pcx) == r) ? 1 : 2 * r;
                for (int cz = pcz - r; cz <= pcz + r; cz += step) {
                    if (cz < minCz || cz > maxCz) {
                        continue;
                    }
                    long column = ChunkPos.pack(cx, cz);
                    if (skip.contains(column) || loaded.contains(column)) {
                        continue;
                    }
                    long distance = (long) (cx - pcx) * (cx - pcx) + (long) (cz - pcz) * (cz - pcz);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = column;
                    }
                }
            }
            if (best != NONE) {
                return best;
            }
        }
        return NONE;
    }
}
