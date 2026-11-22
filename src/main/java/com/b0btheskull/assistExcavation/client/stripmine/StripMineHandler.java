package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge;
import com.b0btheskull.assistExcavation.client.autorepair.AutoRepairHandler;
import com.b0btheskull.assistExcavation.client.config.HotKey.AssistExcavationKeyBindings;
import com.b0btheskull.assistExcavation.client.regionclear.RegionClearHandler;
import com.b0btheskull.assistExcavation.client.sustain.RunSustain;

/**
 * Strip-mining controller: cuts a main corridor with ribs off it at a fixed spacing, torching as it
 * goes, and stops cleanly when anything makes continuing a bad idea.
 *
 * <p>It does not break blocks itself. {@link com.b0btheskull.assistExcavation.client.excavation.ExcavationHandler}
 * already mines a tunnel along the look direction with tool switching, restock, block filtering and
 * the lava guard; this class supplies the heading, the walking, the pattern and the safety, and lets
 * that miner do the digging. Everything the miner already knows how to do keeps working.
 *
 * <p>Nothing here disguises what it is. It is straightforward automation, appropriate for
 * singleplayer or a server you run.
 */
@Environment(EnvType.CLIENT)
public final class StripMineHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    /** Tunnel mode index in {@link Common#getExcavationMode()}. */
    private static final int MODE_TUNNEL = 2;
    /** Ticks to wait for the miner to clear the face before deciding it is done. */
    private static final int FACE_CHECK_GRACE = 2;
    /**
     * Consecutive ticks of Baritone reporting active before we yield the player to it. Baritone can
     * be driven straight from chat ("#mine", "#goto") without going through Auto-Clear, and two
     * things steering the player at once produces a mess. Confirmation ticks mirror
     * AutoClearHandler's, because on an obfuscated build the active signal is inferred and noisy.
     */
    private static final int BARITONE_CONFIRM_TICKS = 20;
    private static final int BARITONE_CONFIRM_TICKS_COARSE = 60;

    private enum State { IDLE, DIG_FACE, ADVANCE, STOPPING }

    private static State state = State.IDLE;
    private static MinePattern pattern = null;
    private static int previousMode = -1;
    private static boolean previousExcavationEnabled = false;
    private static boolean previousFilterEnabled = false;
    private static int blocksSinceTorch = 0;
    private static int faceGrace = 0;
    private static int baritoneActiveTicks = 0;
    private static String pendingReasonKey = null;

    private StripMineHandler() {
    }

    /** Whether a run is active. Read by the HUD and by Auto-Clear's mutual exclusion. */
    public static boolean isEngaged() {
        return state != State.IDLE;
    }

    /** Blocks of main corridor cut this run, for the HUD. */
    public static int travelled() {
        return pattern == null ? 0 : pattern.totalTravelled();
    }

    /** Ribs completed this run, for the HUD. */
    public static int ribsCut() {
        return pattern == null ? 0 : pattern.ribsCut();
    }

    /** Toggle a run on/off from the keybind. */
    public static void requestToggle() {
        if (isEngaged()) {
            stop("message.assist-excavation.stripmine.stopped.manual");
        } else {
            start();
        }
    }

    private static void start() {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        // Auto-Clear also drives the player; the two would fight over movement.
        if (AutoClearHandler.isEngaged()) {
            overlay("message.assist-excavation.stripmine.busy");
            return;
        }
        if (RegionClearHandler.isEngaged()) {
            overlay("message.assist-excavation.busy.regionclear");
            return;
        }

        Direction heading = player.getDirection(); // snapped to a cardinal at engage time
        pattern = new MinePattern(player.blockPosition(), heading,
                Common.getStripCorridorLength(), Common.getStripBranchSpacing(),
                Common.getStripBranchLength());

        // Take over the miner's mode, remembering what to put back.
        previousMode = Common.getExcavationMode();
        previousExcavationEnabled = AssistExcavationKeyBindings.isExcavationEnabled();
        // A strip run must cut the whole corridor, so the selective block whitelist (meant for
        // picking out ores) is suspended for the run and restored when it ends.
        previousFilterEnabled = Common.isBlockFilterEnabled();
        if (previousFilterEnabled) {
            Common.setBlockFilterEnabled(false);
        }
        Common.setExcavationMode(MODE_TUNNEL);
        if (!previousExcavationEnabled) {
            AssistExcavationKeyBindings.setExcavationEnabled(true);
        }

        MovementDriver.release();
        MovementDriver.face(player, heading);
        blocksSinceTorch = 0;
        faceGrace = 0;
        baritoneActiveTicks = 0;
        state = State.DIG_FACE;
        overlay("message.assist-excavation.stripmine.started");
        LOGGER.info("Strip mine engaged: heading {}, spacing {}, rib {}, length {}",
                heading, Common.getStripBranchSpacing(), Common.getStripBranchLength(),
                Common.getStripCorridorLength());
    }

    /** Begin a clean shutdown. Keys are released and settings restored on the next tick. */
    private static void stop(String reasonKey) {
        pendingReasonKey = reasonKey;
        state = State.STOPPING;
    }

    /** Per-tick driver. Registered on END_CLIENT_TICK BEFORE the excavation tick. */
    public static void tick() {
        if (state == State.IDLE) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || client.level == null || player.isDeadOrDying()) {
            // Nothing left to restore into; drop everything without touching the world.
            MovementDriver.release();
            hardReset();
            return;
        }
        if (state == State.STOPPING) {
            finishStop(player);
            return;
        }

        // Auto-Repair owns both hands while it runs. Stand still and let it finish rather than
        // walking off mid-session; forward progress resumes by itself afterwards.
        if (AutoRepairHandler.isEngaged()) {
            MovementDriver.release();
            return;
        }

        // Eating (RunSustain): stand still until the meal is done, then carry on.
        if (RunSustain.isBusy()) {
            MovementDriver.release();
            return;
        }

        if (baritoneTookOver()) {
            stop("message.assist-excavation.stripmine.stopped.baritone");
            return;
        }

        // Fight off whatever wandered in before walking further into it. A creeper ends the run
        // rather than starting a fight — see CorridorDefender.
        CorridorDefender.Result defence = CorridorDefender.defend(player);
        if (defence == CorridorDefender.Result.CREEPER) {
            stop("message.assist-excavation.stripmine.stopped.creeper");
            return;
        }
        if (defence == CorridorDefender.Result.FIGHTING) {
            MovementDriver.release();
            return;
        }

        String reason = RunGuards.check(player, Common.getStripTorchInterval() > 0);
        if (reason != null) {
            stop(reason);
            return;
        }
        if (pattern.corridorComplete()) {
            stop("message.assist-excavation.stripmine.done");
            return;
        }

        // Wall off any cave the corridor has broken into before carrying on. Sealing the hole is
        // what keeps mobs from arriving at all; fighting them one at a time is a losing battle.
        if (BreachSealer.sealOne(player, pattern.currentHeading())) {
            MovementDriver.release();
            return;
        }

        MovementDriver.face(player, pattern.currentHeading());

        switch (state) {
            case DIG_FACE -> tickDigFace(player);
            case ADVANCE -> tickAdvance(player);
            default -> { }
        }
    }

    /**
     * Whether Baritone has started driving the player from outside Auto-Clear. Requires the signal
     * to hold for several ticks so a noisy inferred signal can't end a run spuriously.
     */
    private static boolean baritoneTookOver() {
        if (!BaritoneBridge.isAvailable() || !BaritoneBridge.isActive()) {
            baritoneActiveTicks = 0;
            return false;
        }
        int confirm = BaritoneBridge.idleSignalIsCoarse()
                ? BARITONE_CONFIRM_TICKS_COARSE : BARITONE_CONFIRM_TICKS;
        return ++baritoneActiveTicks >= confirm;
    }

    /**
     * Wait for the miner to clear the blocks ahead. The excavator runs later in the same tick, so
     * we only decide the face is clear after it has had a couple of ticks to work on it.
     */
    private static void tickDigFace(LocalPlayer player) {
        if (!faceIsClear(player)) {
            faceGrace = 0;
            return; // the miner is still chewing through it
        }
        if (++faceGrace < FACE_CHECK_GRACE) {
            return;
        }
        faceGrace = 0;
        MovementDriver.resetProgress();
        state = State.ADVANCE;
    }

    /** Walk forward one block, then hand back to digging. */
    private static void tickAdvance(LocalPlayer player) {
        MovementDriver.walkForward();
        if (!MovementDriver.pollProgress(player)) {
            return; // still walking (or stalled — RunGuards catches a real stall)
        }

        pattern.advanced();
        blocksSinceTorch++;

        int interval = Common.getStripTorchInterval();
        if (interval > 0 && blocksSinceTorch >= interval) {
            if (TorchPlacer.placeAtFeet(player)) {
                blocksSinceTorch = 0;
            }
        }
        state = State.DIG_FACE;
    }

    /**
     * Whether the two blocks the player is about to walk into are gone. Checks foot and head level
     * of the next position; a 3×3 tunnel clears more than this, but foot and head are what actually
     * block walking.
     */
    private static boolean faceIsClear(LocalPlayer player) {
        BlockPos next = pattern.nextWaypoint(player.blockPosition());
        return isPassable(next) && isPassable(next.above());
    }

    private static boolean isPassable(BlockPos pos) {
        BlockState state = client.level.getBlockState(pos);
        return state.isAir() || state.getCollisionShape(client.level, pos).isEmpty();
    }

    /** Release the keys, put the miner's settings back, and report why the run ended. */
    private static void finishStop(LocalPlayer player) {
        MovementDriver.release();
        if (previousMode >= 0) {
            Common.setExcavationMode(previousMode);
        }
        AssistExcavationKeyBindings.setExcavationEnabled(previousExcavationEnabled);
        Common.setBlockFilterEnabled(previousFilterEnabled);
        int blocks = travelled();
        int ribs = ribsCut();
        hardReset();
        if (pendingReasonKey != null) {
            overlay(pendingReasonKey);
            LOGGER.info("Strip mine disengaged: {} ({} blocks, {} ribs)", pendingReasonKey, blocks, ribs);
            pendingReasonKey = null;
        }
    }

    /** Drop all run state without touching the world or the player. */
    private static void hardReset() {
        state = State.IDLE;
        pattern = null;
        previousMode = -1;
        previousExcavationEnabled = false;
        previousFilterEnabled = false;
        blocksSinceTorch = 0;
        faceGrace = 0;
        baritoneActiveTicks = 0;
    }

    private static void overlay(String key) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key));
        }
    }
}
