package com.b0btheskull.assistExcavation.client.autorepair;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import com.b0btheskull.assistExcavation.client.Common;

/**
 * Finds the damaged Mending tools that Auto-Repair should top off, and answers the
 * "is anything worn enough to bother?" question that triggers a session.
 *
 * <p>Only Mending items are considered — XP orbs cannot repair anything else, so a
 * non-Mending tool would make the session run forever without progress.
 */
@Environment(EnvType.CLIENT)
public final class MendingScanner {
    private static final Minecraft client = Minecraft.getInstance();

    private MendingScanner() {
    }

    /** True if {@code stack} carries Mending. False for empty stacks or when the level is gone. */
    public static boolean hasMending(ItemStack stack) {
        if (stack.isEmpty() || client.level == null) {
            return false;
        }
        var enchants = client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        Holder<Enchantment> mending = enchants.getOrThrow(Enchantments.MENDING);
        return EnchantmentHelper.getItemEnchantmentLevel(mending, stack) > 0;
    }

    /** Remaining durability as a fraction of max (1.0 = pristine). 1.0 for non-damageable items. */
    public static double durabilityFraction(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem() || stack.getMaxDamage() <= 0) {
            return 1.0;
        }
        return (double) (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage();
    }

    /** A Mending tool worn past the configured engage threshold — i.e. worth a repair trip. */
    public static boolean needsRepair(ItemStack stack) {
        return stack.isDamageableItem()
                && hasMending(stack)
                && durabilityFraction(stack) < Common.getAutoRepairThresholdPct() / 100.0;
    }

    /** A tool that has reached the configured repair target and can be cycled out of the offhand. */
    public static boolean isToppedOff(ItemStack stack) {
        return !stack.isDamageableItem()
                || durabilityFraction(stack) >= Common.getAutoRepairTargetPct() / 100.0;
    }

    /**
     * Inventory slot (0..35) of the most-worn Mending tool still below the engage threshold, or
     * -1 if there is none. Worst-first so the tool closest to breaking is repaired first.
     *
     * <p>{@code excludeSlot} lets the caller skip a slot it already knows about (typically the
     * hotbar slot the offhand tool came from, which is empty mid-session).
     */
    public static int findWorstDamaged(Inventory inv, int excludeSlot) {
        int worstSlot = -1;
        double worstFrac = Double.MAX_VALUE;
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            if (slot == excludeSlot) {
                continue;
            }
            ItemStack candidate = inv.getItem(slot);
            if (!needsRepair(candidate)) {
                continue;
            }
            double frac = durabilityFraction(candidate);
            if (frac < worstFrac) {
                worstFrac = frac;
                worstSlot = slot;
            }
        }
        return worstSlot;
    }

    /** How many Mending tools are still below the engage threshold (for the HUD). */
    public static int countDamaged(Inventory inv) {
        int count = 0;
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            if (needsRepair(inv.getItem(slot))) {
                count++;
            }
        }
        return count;
    }
}
