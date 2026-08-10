package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.b0btheskull.assistExcavation.client.Common;

/**
 * The stop conditions for an unattended run, evaluated once per tick.
 *
 * <p>This is the part that matters most for leaving a run going for hours: the failure modes are
 * all mundane (out of torches, full inventory, a creeper wandering into the corridor) and the right
 * response to every one of them is to stop cleanly rather than keep flailing.
 *
 * <p>Hostiles are not handled here — {@link CorridorDefender} fights them off, and only a creeper
 * ends a run. Each check returns a translation key naming the reason, or null when it passes.
 */
@Environment(EnvType.CLIENT)
public final class RunGuards {
    private RunGuards() {
    }

    /**
     * The first tripped guard's message key, or null when the run may continue.
     * Order matters only for which reason gets reported when several trip at once.
     */
    public static String check(LocalPlayer player, boolean torchesEnabled) {
        if (player.getHealth() <= Common.getStripHealthFloor()) {
            return "message.assist-excavation.stripmine.stopped.health";
        }
        if (Common.isStripStopInventoryFull() && isInventoryFull(player)) {
            return "message.assist-excavation.stripmine.stopped.inventory";
        }
        if (torchesEnabled && countTorches(player) == 0) {
            return "message.assist-excavation.stripmine.stopped.no_torches";
        }
        if (!hasUsableTool(player)) {
            return "message.assist-excavation.stripmine.stopped.no_tool";
        }
        if (MovementDriver.isStuck()) {
            return "message.assist-excavation.stripmine.stopped.stuck";
        }
        return null;
    }

    /** True when every slot of the main inventory holds an item. */
    private static boolean isInventoryFull(LocalPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (inv.getItem(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Torches in the hotbar. Counted over the hotbar only, deliberately: {@link TorchPlacer} can
     * only place from a hotbar slot, so counting the whole inventory would report torches available
     * while the run quietly stopped lighting itself.
     */
    public static int countTorches(LocalPlayer player) {
        Inventory inv = player.getInventory();
        int total = 0;
        for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(Items.TORCH)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Whether any damageable tool remains that the miner would actually use. Checked after restock
     * and Auto-Repair have had their chance, so this failing means the run genuinely has nothing
     * left to dig with.
     */
    private static boolean hasUsableTool(LocalPlayer player) {
        int threshold = Common.getDurabilityThreshold();
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !stack.isDamageableItem()) {
                continue;
            }
            int remaining = stack.getMaxDamage() - stack.getDamageValue();
            if (threshold <= 0 || remaining > threshold) {
                return true;
            }
        }
        return false;
    }
}
