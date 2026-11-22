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

        // Placing needs an existing block to click against, and the new block lands on the clicked
        // face. Any solid neighbour of the breach will do — notably NOT the corridor side, which is
        // the air the player is standing in.
        Direction toBreach = findSolidAnchor(level, breach);
        if (toBreach == null) {
            return false; // breach is surrounded by air; nothing to build off yet
        }
        BlockPos against = breach.relative(toBreach.getOpposite());
        Vec3 hitVec = Vec3.atCenterOf(against)
                .add(toBreach.getStepX() * 0.5, toBreach.getStepY() * 0.5, toBreach.getStepZ() * 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, toBreach, against, false);

        Inventory inv = player.getInventory();
        int prevSlot = inv.getSelectedSlot();
        if (slot != prevSlot) {
            inv.setSelectedSlot(slot);
            player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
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

    /**
     * A direction pointing <em>into</em> the breach from a solid neighbour, or null if the breach
     * has no solid neighbour to build off. That neighbour is what gets clicked; the new block lands
     * on its face, filling the breach.
     */
    private static Direction findSolidAnchor(ClientLevel level, BlockPos breach) {
        for (Direction dir : Direction.values()) {
            BlockPos neighbour = breach.relative(dir);
            if (!isOpen(level, neighbour)) {
                // Clicking `neighbour` on the face pointing back at the breach places into it.
                return dir.getOpposite();
            }
        }
        return null;
    }
}
