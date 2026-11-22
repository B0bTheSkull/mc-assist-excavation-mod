package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Drops a torch on the corridor floor every so often, so a long run doesn't leave a dark shaft
 * behind it that fills with mobs the moment you walk back down it.
 *
 * <p>Placement is an ordinary use-on-block against the floor the player is standing on, with the
 * held slot switched and restored around it — the same shape as the lava guard's capping placement,
 * minus the rotation spoof, since the floor underfoot is always within reach and roughly underneath
 * where the player is already looking.
 */
@Environment(EnvType.CLIENT)
public final class TorchPlacer {
    private static final Minecraft client = Minecraft.getInstance();

    private TorchPlacer() {
    }

    /**
     * Place a torch on the floor beneath the player. Returns true if a placement was attempted.
     * Caller decides when — this class has no schedule of its own.
     */
    public static boolean placeAtFeet(LocalPlayer player) {
        if (client.gameMode == null || client.level == null) {
            return false;
        }
        int slot = findTorchHotbarSlot(player);
        if (slot < 0) {
            return false;
        }

        BlockPos floor = player.blockPosition().below();
        if (client.level.getBlockState(floor).isAir()) {
            return false; // nothing to stand a torch on
        }
        BlockPos target = floor.above();
        if (!client.level.getBlockState(target).isAir()) {
            return false; // occupied — don't fight whatever is there
        }

        Vec3 hitVec = Vec3.atCenterOf(floor).add(0.0, 0.5, 0.0);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, floor, false);

        Inventory inv = player.getInventory();
        int prevSlot = inv.getSelectedSlot();
        if (slot != prevSlot) {
            inv.setSelectedSlot(slot);
            player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
        if (slot != prevSlot) {
            inv.setSelectedSlot(prevSlot);
            player.connection.send(new ServerboundSetCarriedItemPacket(prevSlot));
        }
        return true;
    }

    /** Hotbar slot holding torches, or -1. Only the hotbar — placing can't reach deeper. */
    private static int findTorchHotbarSlot(LocalPlayer player) {
        Inventory inv = player.getInventory();
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.is(Items.TORCH)) {
                return slot;
            }
        }
        return -1;
    }
}
