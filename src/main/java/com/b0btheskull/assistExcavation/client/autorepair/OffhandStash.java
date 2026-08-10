package com.b0btheskull.assistExcavation.client.autorepair;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * Owns the offhand while a repair session runs: parks whatever was in the offhand, feeds tools
 * through it, and puts everything back exactly where it came from.
 *
 * <p>All moves go through {@link ContainerInput#SWAP} on the player's own inventory menu — the
 * same mechanism the miner's tool-restock uses. Swaps are silently dropped by the server if
 * another screen is open, so every entry point checks {@link #canOperate} first and the caller
 * retries on the next tick rather than losing track of an item.
 */
@Environment(EnvType.CLIENT)
public final class OffhandStash {
    private static final Minecraft client = Minecraft.getInstance();

    /** SWAP button that addresses the offhand slot (0..8 address hotbar slots). */
    private static final int OFFHAND_BUTTON = 40;
    /** Container-slot offset of the hotbar in the player inventory menu (inv 0..8 -> 36..44). */
    private static final int HOTBAR_CONTAINER_OFFSET = 36;

    /** Inventory slot holding the displaced offhand item, or -1 when the offhand started empty. */
    private static int stashSlot = -1;
    /** Inventory slot the tool currently in the offhand came from, or -1 when none is held. */
    private static int toolOriginSlot = -1;

    private OffhandStash() {
    }

    /** True when a SWAP will actually be accepted (no other screen open, game mode present). */
    public static boolean canOperate(LocalPlayer player) {
        return client.gameMode != null && player.containerMenu == player.inventoryMenu;
    }

    /** Whether a tool is currently parked in the offhand by us. */
    public static boolean holdsTool() {
        return toolOriginSlot >= 0;
    }

    /** Inventory slot the offhand tool came from, or -1. Used to skip it when scanning. */
    public static int toolOriginSlot() {
        return toolOriginSlot;
    }

    /**
     * Move the current offhand item (if any) out to a free inventory slot.
     * Returns false if the offhand is occupied and there is nowhere to put it.
     */
    public static boolean stashOffhand(LocalPlayer player) {
        if (!canOperate(player)) {
            return false;
        }
        if (player.getOffhandItem().isEmpty()) {
            stashSlot = -1;
            return true;
        }
        int free = findFreeSlot(player.getInventory());
        if (free < 0) {
            return false;
        }
        swapWithOffhand(player, free);
        stashSlot = free;
        return true;
    }

    /** Move the tool at {@code invSlot} into the (already empty) offhand. */
    public static boolean putToolInOffhand(LocalPlayer player, int invSlot) {
        if (!canOperate(player) || invSlot < 0 || !player.getOffhandItem().isEmpty()) {
            return false;
        }
        swapWithOffhand(player, invSlot);
        toolOriginSlot = invSlot;
        return true;
    }

    /** Send the offhand tool back to the slot it came from. */
    public static boolean returnToolFromOffhand(LocalPlayer player) {
        if (toolOriginSlot < 0) {
            return true;
        }
        if (!canOperate(player)) {
            return false;
        }
        swapWithOffhand(player, toolOriginSlot);
        toolOriginSlot = -1;
        return true;
    }

    /** Put the originally-stashed offhand item back. No-op when the offhand started empty. */
    public static boolean restoreStash(LocalPlayer player) {
        if (stashSlot < 0) {
            return true;
        }
        if (!canOperate(player)) {
            return false;
        }
        swapWithOffhand(player, stashSlot);
        stashSlot = -1;
        return true;
    }

    /** True once both the tool and the stashed item are back where they belong. */
    public static boolean isClear() {
        return toolOriginSlot < 0 && stashSlot < 0;
    }

    /**
     * Drop all bookkeeping without touching the inventory. Only for cases where the inventory is
     * gone anyway (world unload, death, disconnect) and a swap would be meaningless.
     */
    public static void forget() {
        stashSlot = -1;
        toolOriginSlot = -1;
    }

    /** Swap an inventory slot with the offhand. */
    private static void swapWithOffhand(LocalPlayer player, int invSlot) {
        client.gameMode.handleContainerInput(player.inventoryMenu.containerId,
                toContainerSlot(invSlot), OFFHAND_BUTTON, ContainerInput.SWAP, player);
    }

    /**
     * Inventory index -&gt; player-inventory-menu container slot. The main inventory (9..35) maps
     * 1:1; the hotbar (0..8) sits at the end of the menu at 36..44.
     */
    private static int toContainerSlot(int invSlot) {
        return invSlot < Inventory.SELECTION_SIZE ? invSlot + HOTBAR_CONTAINER_OFFSET : invSlot;
    }

    /** A free slot to park the displaced offhand item, preferring the main inventory. */
    private static int findFreeSlot(Inventory inv) {
        for (int slot = Inventory.SELECTION_SIZE; slot < Inventory.INVENTORY_SIZE; slot++) {
            if (inv.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty()) {
                return slot;
            }
        }
        return -1;
    }
}
