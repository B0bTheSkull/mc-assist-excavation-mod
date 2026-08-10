package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import com.b0btheskull.assistExcavation.client.excavation.BlockSupply;
import com.b0btheskull.assistExcavation.client.excavation.PlacedBlockRegistry;

/**
 * Walls off the cave openings a corridor breaks into.
 *
 * <p>This is the part that actually makes an unattended run survivable: fighting mobs one at a time
 * is losing a slow battle, whereas sealing the hole they come through ends the supply. It is also
 * why a strip mine stays lit — a sealed, torched corridor spawns nothing.
 *
 * <p>A breach is a hole in the corridor's shell: a position immediately outside the tunnel
 * cross-section that is open, with more open space behind it. A one-block pocket in the wall is not
 * worth a block, but a hole into a cavern is.
 */
@Environment(EnvType.CLIENT)
public final class BreachSealer {
    private static final Minecraft client = Minecraft.getInstance();

    /** How many open blocks behind a hole make it a cave rather than a pocket. */
    private static final int CAVE_DEPTH = 2;

    private BreachSealer() {
    }

    /**
     * Seal one breach around the player if there is one in reach. Returns true if a block was
     * placed, in which case the caller should hold position for the tick.
     *
     * <p>One per tick deliberately: placements are ordinary use-on-block interactions, and firing a
     * burst of them looks and behaves worse than sealing a wall over a few ticks.
     */
    public static boolean sealOne(LocalPlayer player, Direction heading) {
        if (client.level == null || client.gameMode == null) {
            return false;
        }
        ClientLevel level = client.level;
        BlockPos breach = findBreach(player, level, heading);
        if (breach == null) {
            return false;
        }

        int slot = BlockSupply.findOrRestockBlockSlot(player, level, breach);
        if (slot < 0) {
            return false; // nothing to wall it with; RunGuards will end the run if it matters
        }

        // Place against the corridor-side face, so the block lands in the breach position.
        Direction face = faceTowardCorridor(player, breach);
        BlockPos against = breach.relative(face);
        if (level.getBlockState(against).isAir()) {
            return false; // nothing solid to click against from here
        }
        Vec3 hitVec = Vec3.atCenterOf(against)
                .add(face.getOpposite().getStepX() * 0.5,
                        face.getOpposite().getStepY() * 0.5,
                        face.getOpposite().getStepZ() * 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, face.getOpposite(), against, false);

        Inventory inv = player.getInventory();
        int prevSlot = inv.getSelectedSlot();
        if (slot != prevSlot) {
            inv.setSelectedSlot(slot);
            player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
        // Remember it, or the miner would cheerfully break the wall open again next tick.
        PlacedBlockRegistry.recordPermanent(breach);
        if (slot != prevSlot) {
            inv.setSelectedSlot(prevSlot);
            player.connection.send(new ServerboundSetCarriedItemPacket(prevSlot));
        }
        return true;
    }

    /**
     * The nearest open shell position around the player's corridor segment that opens into a cave,
     * or null. Only the two blocks either side, the ceiling and the floor are considered — those
     * are the faces of a walking-height corridor.
     */
    private static BlockPos findBreach(LocalPlayer player, ClientLevel level, Direction heading) {
        double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        double reachSq = reach * reach;
        Vec3 eye = player.getEyePosition();
        BlockPos feet = player.blockPosition();

        Direction left = heading.getCounterClockWise();
        Direction right = heading.getClockWise();

        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;

        // Foot and head level, both walls; plus ceiling above the head and floor below the feet.
        BlockPos[] candidates = {
                feet.relative(left), feet.above().relative(left),
                feet.relative(right), feet.above().relative(right),
                feet.above(2), feet.below(),
        };
        Direction[] outward = { left, left, right, right, Direction.UP, Direction.DOWN };

        for (int i = 0; i < candidates.length; i++) {
            BlockPos pos = candidates[i];
            if (!isOpen(level, pos) || !opensIntoCave(level, pos, outward[i])) {
                continue;
            }
            double dx = pos.getX() + 0.5 - eye.x;
            double dy = pos.getY() + 0.5 - eye.y;
            double dz = pos.getZ() + 0.5 - eye.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > reachSq || distSq >= bestDistSq) {
                continue;
            }
            best = pos;
            bestDistSq = distSq;
        }
        return best;
    }

    /** Whether more open space lies behind a hole — a cave, rather than a one-block pocket. */
    private static boolean opensIntoCave(ClientLevel level, BlockPos pos, Direction outward) {
        BlockPos cursor = pos;
        for (int i = 0; i < CAVE_DEPTH; i++) {
            cursor = cursor.relative(outward);
            if (!isOpen(level, cursor)) {
                return false;
            }
        }
        return true;
    }

    /** Air or any other non-colliding block a mob could walk or fall through. */
    private static boolean isOpen(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.getCollisionShape(level, pos).isEmpty();
    }

    /** The face of the breach that points back at the player, to click against. */
    private static Direction faceTowardCorridor(LocalPlayer player, BlockPos breach) {
        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(breach);
        Vec3 toPlayer = eye.subtract(center);
        return Direction.getApproximateNearest(toPlayer.x, toPlayer.y, toPlayer.z);
    }
}
