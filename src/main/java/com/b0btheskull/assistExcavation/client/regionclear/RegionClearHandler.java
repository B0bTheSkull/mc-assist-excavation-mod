package com.b0btheskull.assistExcavation.client.regionclear;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneRegion;
import com.b0btheskull.assistExcavation.client.stripmine.StripMineHandler;
import com.b0btheskull.assistExcavation.client.sustain.RunSustain;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Region Clear controller: clears every Filter-tab block inside Baritone's selection box, however
 * big, then removes the scaffolding Baritone built to reach them.
 *
 * <p>The corners are Baritone's own selection ({@code sel 1} / {@code sel 2}), set from the corner
 * keybinds or typed by hand, and Baritone draws the box. A run uses the most recently added box, so
 * a stale selection left over from earlier can't silently widen it.
 *
 * <p>The box is worked a chunk column at a time, because Baritone's builder recalculates its whole
 * schematic on the client thread and one huge build would freeze the game:
 * <pre>
 *   SCANNING ──(nearest column with targets)──▶ CLEARING ──(build done / stuck)──▶ SCANNING
 *       │ (nothing loaded has targets, part of the box unloaded)
 *       ▼
 *   TRAVELLING ──(rescans on the way; targets found / arrived)──▶ CLEARING / SCANNING
 *   nothing left anywhere ──▶ CLEANUP (one build per column) ──▶ IDLE
 * </pre>
 * Scans run on a worker thread ({@link RegionScanner}). Each column is a Baritone build of a mask
 * schematic (see {@link BaritoneRegion}), which is what gets pillaring, bridging and breaking through
 * leaves for free. A column Baritone gets stuck on, or finishes without clearing anything, is marked
 * failed and skipped, so one unreachable log doesn't end a run over a whole forest.
 *
 * <p>Like Auto-Clear it is plain automation, for singleplayer or a server that allows it.
 */
@Environment(EnvType.CLIENT)
public final class RegionClearHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    // Ticks after starting a build or a walk before we trust the idle signal.
    private static final int STARTUP_GRACE_TICKS = 20;
    // Consecutive idle ticks required before a build counts as finished.
    private static final int IDLE_CONFIRM_TICKS = 10;
    // Same, when idle has to be inferred from movement (walking, or an unreadable builder flag).
    private static final int IDLE_CONFIRM_TICKS_COARSE = 60;
    // The builder pauses itself on a block it can't reach and then reports busy forever. Busy with
    // no movement, no block breaking and no path for this long is treated as stuck. Path calculation
    // gives up within ~2 s, so 6 s of standing still is never a builder that's merely thinking.
    private static final int STUCK_TICKS = 120;
    // How often to rescan while walking toward an unloaded part of the box.
    private static final int TRAVEL_RESCAN_TICKS = 40;
    // Consecutive failed scans (reads racing chunk updates) before giving up.
    private static final int MAX_SCAN_FAILURES = 5;

    private enum State { IDLE, SCANNING, CLEARING, TRAVELLING, CLEANUP }

    private enum Progress { WORKING, FINISHED, STUCK }

    private static State state = State.IDLE;
    private static ClientLevel runLevel = null;
    private static RegionSnapshot snapshot = null;
    private static CompletableFuture<RegionScanner.Result> pendingScan = null;
    // Columns already dealt with (loaded and empty, or walked to), never picked as a travel target.
    private static final LongOpenHashSet seen = new LongOpenHashSet();
    // Columns Baritone couldn't finish; skipped for the rest of the run.
    private static final LongOpenHashSet failed = new LongOpenHashSet();
    private static final ArrayDeque<RegionSnapshot.Cleanup> cleanupQueue = new ArrayDeque<>();
    private static RegionScanner.Piece currentPiece = null;
    private static long travelColumn = RegionScanner.NONE;
    private static boolean firstScan = true;
    private static int scanFailures = 0;
    private static int travelRescan = 0;
    private static int remaining = 0;
    private static int unreachable = 0;

    private static int graceTicks = 0;
    private static int idleTicks = 0;
    private static int stallTicks = 0;
    private static BlockPos lastPos = null;
    private static float lastHealth = 0f;

    private RegionClearHandler() {
    }

    /** Whether a run is active. Read by the other drivers' mutual exclusion, the excavator and the HUD. */
    public static boolean isEngaged() {
        return state != State.IDLE;
    }

    /** Whether the run has moved on to removing scaffolding. For the HUD. */
    public static boolean isCleaningUp() {
        return state == State.CLEANUP;
    }

    /** Whether the run is walking toward a part of the box that isn't loaded. For the HUD. */
    public static boolean isTravelling() {
        return state == State.TRAVELLING;
    }

    /** Targets left in the loaded part of the box, as of the last scan. For the HUD. */
    public static int remaining() {
        return remaining;
    }

    /** Set selection corner 1 or 2 at the block under the crosshair, or at the player's feet. */
    public static void markCorner(int corner) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        if (!BaritoneBridge.isAvailable()) {
            overlay("message.assist-excavation.regionclear.no_baritone");
            return;
        }
        BlockPos pos = client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                ? hit.getBlockPos() : player.blockPosition();
        if (BaritoneRegion.markCorner(corner, pos)) {
            overlay("message.assist-excavation.regionclear.corner", corner, pos.getX(), pos.getY(), pos.getZ());
        } else {
            overlay("message.assist-excavation.regionclear.corner_failed");
        }
    }

    /** Start or stop a run (called from the keybind). */
    public static void requestToggle() {
        if (isEngaged()) {
            stop("message.assist-excavation.regionclear.stopped.manual");
        } else {
            start();
        }
    }

    private static void start() {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) {
            return;
        }
        // Auto-Clear and strip mine both drive the player too.
        if (AutoClearHandler.isEngaged() || StripMineHandler.isEngaged()) {
            overlay("message.assist-excavation.regionclear.busy");
            return;
        }
        if (!BaritoneRegion.isAvailable()) {
            overlay("message.assist-excavation.regionclear.no_baritone");
            return;
        }
        List<BoundingBox> selections = BaritoneRegion.selections();
        if (selections.isEmpty()) {
            overlay("message.assist-excavation.regionclear.no_selection");
            return;
        }
        if (Common.getBlockWhitelist().isEmpty()) {
            overlay("message.assist-excavation.regionclear.no_blocks");
            return;
        }
        String blocker = BaritoneRegion.buildBlocker();
        if (blocker != null) {
            overlay(blocker);
            return;
        }
        List<Item> scaffold = BaritoneRegion.throwawayItems();
        if (!ensureScaffoldInHotbar(player, scaffold)) {
            overlay("message.assist-excavation.regionclear.no_scaffold", itemNames(scaffold));
            return;
        }
        if (Common.isAutoClearStopInventoryFull() && isInventoryFull(player)) {
            overlay("message.assist-excavation.regionclear.inventory_full");
            return;
        }

        // Baritone appends new selections, so the last one is the box most recently marked.
        List<BoundingBox> box = List.of(selections.get(selections.size() - 1));
        reset();
        snapshot = new RegionSnapshot(box, Common.getBlockWhitelist(), Common.getBlockBlacklist(),
                Common.isProtectBlockEntities(), scaffold);
        runLevel = level;
        lastHealth = player.getHealth();
        state = State.SCANNING;
        submitScan(player);
        overlay("message.assist-excavation.regionclear.started");
        LOGGER.info("Region Clear engaged: {}", snapshot.bounds());
    }

    /** Per-tick guard and state driver. Registered on END_CLIENT_TICK BEFORE the excavation tick. */
    public static void tick() {
        if (state == State.IDLE) {
            return;
        }
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) {
            // Lost the world: Baritone's run went with it. Drop out quietly.
            reset();
            return;
        }
        if (level != runLevel) {
            stop("message.assist-excavation.regionclear.stopped.manual");
            return;
        }
        if (player.isDeadOrDying()) {
            stop("message.assist-excavation.regionclear.stopped.health");
            return;
        }

        float health = player.getHealth();
        // With run defence on, a hit is something to fight back against rather than a reason to quit.
        boolean tookDamage = health < lastHealth && !Common.isRunDefense();
        if (Common.isAutoClearStopLowHealth()
                && (tookDamage || health <= Common.getAutoClearHealthThreshold())) {
            stop("message.assist-excavation.regionclear.stopped.health");
            return;
        }
        lastHealth = health;

        if (Common.isAutoClearStopInventoryFull() && isInventoryFull(player)) {
            stop("message.assist-excavation.regionclear.stopped.inventory");
            return;
        }

        if (state != State.CLEANUP) {
            snapshot.observe(player, level);
        }

        // Eating or run defence has Baritone paused: hold every timer, and give the build a fresh
        // grace period once it resumes.
        if (RunSustain.isBusy()) {
            graceTicks = STARTUP_GRACE_TICKS;
            idleTicks = 0;
            stallTicks = 0;
            lastPos = null;
            return;
        }

        switch (state) {
            case SCANNING -> {
                if (pendingScan != null && pendingScan.isDone()) {
                    applyScan(player, level, takeScan());
                }
            }
            case CLEARING -> tickClearing(player);
            case TRAVELLING -> tickTravelling(player, level);
            case CLEANUP -> tickCleanup(player);
            default -> { }
        }
    }

    // ---- Scanning ----

    private static void submitScan(LocalPlayer player) {
        LongOpenHashSet skip = new LongOpenHashSet(seen);
        skip.addAll(failed);
        pendingScan = RegionScanner.scan(runLevel, snapshot, player.blockPosition(), skip);
    }

    private static RegionScanner.Result takeScan() {
        CompletableFuture<RegionScanner.Result> done = pendingScan;
        pendingScan = null;
        try {
            return done.getNow(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decide what to do with a finished scan: clear the nearest column, walk on, or wrap up. */
    private static void applyScan(LocalPlayer player, ClientLevel level, RegionScanner.Result result) {
        if (result == null) {
            if (++scanFailures >= MAX_SCAN_FAILURES) {
                stop("message.assist-excavation.regionclear.scan_failed");
            } else {
                submitScan(player);
            }
            return;
        }
        scanFailures = 0;
        absorb(result);

        RegionScanner.Piece next = nearestCandidate(result, player);
        if (next != null) {
            startPiece(player, next);
        } else if (result.nearestUnseen() != RegionScanner.NONE) {
            startTravel(player, result.nearestUnseen());
        } else if (firstScan) {
            stop("message.assist-excavation.regionclear.no_targets");
        } else {
            finishClearing(player, level);
        }
    }

    /** Fold a scan into the run's bookkeeping, including whether the last column made progress. */
    private static void absorb(RegionScanner.Result result) {
        seen.addAll(result.emptyColumns());
        if (currentPiece != null) {
            RegionScanner.Piece again = result.find(currentPiece.column());
            if (again != null && again.count() >= currentPiece.count()) {
                // The builder called it done without clearing anything there: out of reach.
                failed.add(currentPiece.column());
                LOGGER.info("Region Clear: skipping column {} ({} target(s) out of reach)",
                        ChunkPos.unpack(currentPiece.column()), again.count());
            }
            currentPiece = null;
        }
        int open = 0;
        int blocked = 0;
        for (RegionScanner.Piece p : result.pieces()) {
            if (failed.contains(p.column())) {
                blocked += p.count();
            } else {
                open += p.count();
            }
        }
        remaining = open;
        unreachable = blocked;
    }

    private static RegionScanner.Piece nearestCandidate(RegionScanner.Result result, LocalPlayer player) {
        BlockPos from = player.blockPosition();
        RegionScanner.Piece best = null;
        double bestDistance = Double.MAX_VALUE;
        for (RegionScanner.Piece p : result.pieces()) {
            if (failed.contains(p.column())) {
                continue;
            }
            double d = p.distanceSq(from);
            if (d < bestDistance) {
                bestDistance = d;
                best = p;
            }
        }
        return best;
    }

    // ---- Clearing a column ----

    private static void startPiece(LocalPlayer player, RegionScanner.Piece piece) {
        firstScan = false;
        if (!BaritoneRegion.startBuild("region-clear", piece.box(snapshot.bounds()), snapshot::isTarget)) {
            failed.add(piece.column());
            state = State.SCANNING;
            submitScan(player);
            return;
        }
        currentPiece = piece;
        state = State.CLEARING;
        enterWork();
    }

    private static void tickClearing(LocalPlayer player) {
        Progress progress = pollBuilder(player);
        if (progress == Progress.WORKING) {
            return;
        }
        if (progress == Progress.STUCK) {
            BaritoneBridge.stop();
            failed.add(currentPiece.column());
            LOGGER.info("Region Clear: stuck in column {}, skipping it", ChunkPos.unpack(currentPiece.column()));
            currentPiece = null;
        }
        state = State.SCANNING;
        submitScan(player);
    }

    // ---- Walking to unloaded parts of the box ----

    private static void startTravel(LocalPlayer player, long column) {
        firstScan = false;
        travelColumn = column;
        BoundingBox box = snapshot.bounds();
        int x = Math.clamp(SectionPos.sectionToBlockCoord(ChunkPos.getX(column)) + 8, box.minX(), box.maxX());
        int z = Math.clamp(SectionPos.sectionToBlockCoord(ChunkPos.getZ(column)) + 8, box.minZ(), box.maxZ());
        if (!BaritoneRegion.travelTo(x, z)) {
            seen.add(column);
            state = State.SCANNING;
            submitScan(player);
            return;
        }
        state = State.TRAVELLING;
        travelRescan = TRAVEL_RESCAN_TICKS;
        enterWork();
    }

    private static void tickTravelling(LocalPlayer player, ClientLevel level) {
        if (pendingScan != null && pendingScan.isDone()) {
            RegionScanner.Result result = takeScan();
            if (result != null) {
                absorb(result);
                RegionScanner.Piece next = nearestCandidate(result, player);
                if (next != null) {
                    BaritoneBridge.stop();
                    startPiece(player, next);
                    return;
                }
                if (result.nearestUnseen() == RegionScanner.NONE) {
                    BaritoneBridge.stop();
                    finishClearing(player, level);
                    return;
                }
            }
        }
        if (pendingScan == null && --travelRescan <= 0) {
            travelRescan = TRAVEL_RESCAN_TICKS;
            submitScan(player);
        }

        Progress progress = pollTravel(player);
        if (progress == Progress.WORKING) {
            return;
        }
        // Arrived, or couldn't get there: either way that column is dealt with.
        BaritoneBridge.stop();
        seen.add(travelColumn);
        travelColumn = RegionScanner.NONE;
        state = State.SCANNING;
        if (pendingScan == null) {
            submitScan(player);
        }
    }

    // ---- Cleanup ----

    private static void finishClearing(LocalPlayer player, ClientLevel level) {
        if (Common.isRegionClearCleanup()) {
            cleanupQueue.clear();
            cleanupQueue.addAll(snapshot.planCleanup(level, player.blockPosition()));
            int pieces = cleanupQueue.stream().mapToInt(RegionSnapshot.Cleanup::pieces).sum();
            if (nextCleanup()) {
                overlay("message.assist-excavation.regionclear.cleanup", pieces);
                LOGGER.info("Region Clear: removing {} scaffold block(s)", pieces);
                return;
            }
        }
        finish();
    }

    private static boolean nextCleanup() {
        while (!cleanupQueue.isEmpty()) {
            RegionSnapshot.Cleanup cleanup = cleanupQueue.poll();
            if (BaritoneRegion.startBuild("region-clear-cleanup", cleanup.bounds(), cleanup.mask())) {
                state = State.CLEANUP;
                enterWork();
                return true;
            }
        }
        return false;
    }

    private static void tickCleanup(LocalPlayer player) {
        Progress progress = pollBuilder(player);
        if (progress == Progress.WORKING) {
            return;
        }
        if (progress == Progress.STUCK) {
            BaritoneBridge.stop();
        }
        if (!nextCleanup()) {
            finish();
        }
    }

    private static void finish() {
        if (unreachable > 0) {
            stop("message.assist-excavation.regionclear.done.unreachable", unreachable);
        } else {
            stop("message.assist-excavation.regionclear.done");
        }
    }

    // ---- Progress signals ----

    private static Progress pollBuilder(LocalPlayer player) {
        // Read every tick, grace included: on an obfuscated build this is the probe that works out
        // which process boolean is isActive(), while the build is certainly running.
        Boolean builder = BaritoneRegion.builderActive();
        if (graceTicks > 0) {
            graceTicks--;
            return Progress.WORKING;
        }
        boolean destroying = client.gameMode != null && client.gameMode.isDestroying();
        boolean pathing = BaritoneBridge.isPathing();
        boolean busy = builder != null ? builder : (pathing || destroying);
        int confirm = builder != null ? IDLE_CONFIRM_TICKS : IDLE_CONFIRM_TICKS_COARSE;
        return progress(player, busy, pathing || destroying, confirm);
    }

    private static Progress pollTravel(LocalPlayer player) {
        boolean active = BaritoneBridge.isActive();
        if (graceTicks > 0) {
            graceTicks--;
            return Progress.WORKING;
        }
        return progress(player, active, BaritoneBridge.isPathing(), IDLE_CONFIRM_TICKS_COARSE);
    }

    private static Progress progress(LocalPlayer player, boolean busy, boolean acting, int idleConfirm) {
        if (!busy) {
            return ++idleTicks >= idleConfirm ? Progress.FINISHED : Progress.WORKING;
        }
        idleTicks = 0;
        BlockPos pos = player.blockPosition();
        boolean moved = !pos.equals(lastPos);
        lastPos = pos;
        if (moved || acting) {
            stallTicks = 0;
            return Progress.WORKING;
        }
        return ++stallTicks >= STUCK_TICKS ? Progress.STUCK : Progress.WORKING;
    }

    private static void enterWork() {
        graceTicks = STARTUP_GRACE_TICKS;
        idleTicks = 0;
        stallTicks = 0;
        lastPos = null;
    }

    // ---- Ending ----

    /** End the run: stop Baritone, drop state, report why. */
    private static void stop(String reasonKey, Object... args) {
        BaritoneBridge.stop();
        reset();
        overlay(reasonKey, args);
        LOGGER.info("Region Clear disengaged: {}", reasonKey);
    }

    private static void reset() {
        state = State.IDLE;
        runLevel = null;
        snapshot = null;
        pendingScan = null; // an in-flight scan finishes on its own and is ignored
        seen.clear();
        failed.clear();
        cleanupQueue.clear();
        currentPiece = null;
        travelColumn = RegionScanner.NONE;
        firstScan = true;
        scanFailures = 0;
        travelRescan = 0;
        remaining = 0;
        unreachable = 0;
        graceTicks = 0;
        idleTicks = 0;
        stallTicks = 0;
        lastPos = null;
    }

    // ---- Inventory ----

    /**
     * Baritone only pillars with scaffold items from the hotbar. If there are none there but some in
     * the main inventory, pull a stack down into an empty hotbar slot (a silent inventory swap, so
     * gated like the other restocks). Returns whether the hotbar now holds any.
     */
    private static boolean ensureScaffoldInHotbar(LocalPlayer player, List<Item> scaffold) {
        Inventory inv = player.getInventory();
        int emptyHotbar = -1;
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty()) {
                if (emptyHotbar < 0) {
                    emptyHotbar = slot;
                }
            } else if (scaffold.contains(stack.getItem())) {
                return true;
            }
        }
        if (emptyHotbar < 0 || !Common.isRestockBlocks() || Common.isServerSafe()
                || client.gameMode == null || player.containerMenu != player.inventoryMenu) {
            return false;
        }
        for (int slot = Inventory.SELECTION_SIZE; slot < Inventory.INVENTORY_SIZE; slot++) {
            if (scaffold.contains(inv.getItem(slot).getItem())) {
                client.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, emptyHotbar,
                        ContainerInput.SWAP, player);
                return true;
            }
        }
        return false;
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

    private static String itemNames(List<Item> items) {
        return items.stream()
                .map(item -> new ItemStack(item).getHoverName().getString())
                .collect(Collectors.joining(", "));
    }

    private static void overlay(String key, Object... args) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key, args));
        }
    }
}
