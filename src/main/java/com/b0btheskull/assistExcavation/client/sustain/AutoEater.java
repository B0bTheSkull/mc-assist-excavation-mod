package com.b0btheskull.assistExcavation.client.sustain;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import net.minecraft.world.item.consume_effects.TeleportRandomlyConsumeEffect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;

/**
 * Eats when hunger runs low during automation, so a long run doesn't grind to a halt on an empty
 * food bar.
 *
 * <p>Only safe food is considered: nothing with a harmful or neutral status effect (rotten flesh,
 * spider eyes, pufferfish, poisonous potatoes), nothing that teleports (chorus fruit), no suspicious
 * stew (its effect is a gamble), and never golden apples, which are worth keeping for emergencies.
 * Among the rest the most filling item wins.
 *
 * <p>Eating starts with the use-item action directly rather than a right-click, so whatever block
 * the player happens to be looking at is never interacted with. The use key is then held for the
 * duration, because vanilla releases an item in use the moment that key is up.
 */
@Environment(EnvType.CLIENT)
final class AutoEater {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    /** Longest any food takes to eat, plus slack for lag; an eat that never completes gives up here. */
    private static final int EAT_TIMEOUT_TICKS = 100;
    /** Ticks for the use action to take hold before giving up on this attempt. */
    private static final int START_TIMEOUT_TICKS = 5;

    private static boolean eating = false;
    private static boolean started = false;
    private static int eatSlot = -1;
    private static int previousSlot = -1;
    private static int ticks = 0;
    private static boolean warnedNoFood = false;

    private AutoEater() {
    }

    static boolean isEating() {
        return eating;
    }

    /** Hunger is at or below the configured threshold and the player can eat. */
    static boolean isHungry(LocalPlayer player) {
        boolean hungry = player.getFoodData().getFoodLevel() <= Common.getAutoEatHunger() && player.canEat(false);
        if (!hungry) {
            warnedNoFood = false; // warn again next time hunger drops and there's still nothing
        }
        return hungry;
    }

    /**
     * Pick the best safe food and hold it, pulling a stack into an empty hotbar slot if the hotbar
     * has none. Returns false when there is nothing safe to eat, warning once per hungry spell.
     */
    static boolean begin(LocalPlayer player) {
        Inventory inv = player.getInventory();
        int slot = bestFood(inv, 0, Inventory.SELECTION_SIZE);
        if (slot < 0) {
            slot = restockFood(player);
        }
        if (slot < 0) {
            if (!warnedNoFood) {
                warnedNoFood = true;
                overlay("message.assist-excavation.sustain.no_food");
            }
            return false;
        }
        previousSlot = inv.getSelectedSlot();
        eatSlot = slot;
        select(player, slot);
        eating = true;
        started = false;
        ticks = 0;
        overlay("message.assist-excavation.sustain.eating", inv.getItem(slot).getHoverName());
        LOGGER.info("Auto-Eat: pausing to eat {} (hunger {})", inv.getItem(slot).getHoverName().getString(),
                player.getFoodData().getFoodLevel());
        return true;
    }

    /** One tick of eating. Returns false once the meal is over (the held slot is already restored). */
    static boolean tick(LocalPlayer player) {
        if (!eating) {
            return false;
        }
        ticks++;
        if (client.gameMode == null) {
            finish(player);
            return false;
        }
        if (!started) {
            if (player.getInventory().getSelectedSlot() != eatSlot) {
                select(player, eatSlot);
            }
            if (!player.isUsingItem()) {
                client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            }
            client.options.keyUse.setDown(true);
            started = player.isUsingItem();
            if (!started && ticks >= START_TIMEOUT_TICKS) {
                finish(player);
                return false;
            }
            return true;
        }
        if (player.isUsingItem() && ticks < EAT_TIMEOUT_TICKS) {
            client.options.keyUse.setDown(true);
            return true;
        }
        finish(player);
        return false;
    }

    /** Stop eating now, or tidy up after a finished meal, and put the held slot back. */
    static void finish(LocalPlayer player) {
        if (!eating) {
            return;
        }
        client.options.keyUse.setDown(false);
        if (player != null) {
            if (player.isUsingItem() && client.gameMode != null) {
                client.gameMode.releaseUsingItem(player);
            }
            if (previousSlot >= 0 && previousSlot < Inventory.SELECTION_SIZE
                    && player.getInventory().getSelectedSlot() != previousSlot) {
                select(player, previousSlot);
            }
        }
        eating = false;
        started = false;
        eatSlot = -1;
        previousSlot = -1;
        ticks = 0;
    }

    /** The most filling safe food in inventory slots [from, to), or -1. */
    private static int bestFood(Inventory inv, int from, int to) {
        int best = -1;
        float bestScore = 0f;
        for (int slot = from; slot < to; slot++) {
            ItemStack stack = inv.getItem(slot);
            FoodProperties food = stack.get(DataComponents.FOOD);
            if (food == null || !isSafe(stack)) {
                continue;
            }
            float score = food.nutrition() + food.saturation();
            if (score > bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    /**
     * Swap the best safe food from the main inventory into an empty hotbar slot. A silent inventory
     * swap, so skipped in server-safe mode, and only into an empty slot so no tool gets displaced
     * from the hotbar Baritone picks tools from. Returns the hotbar slot, or -1.
     */
    private static int restockFood(LocalPlayer player) {
        if (Common.isServerSafe() || client.gameMode == null || player.containerMenu != player.inventoryMenu) {
            return -1;
        }
        Inventory inv = player.getInventory();
        int empty = -1;
        for (int slot = 0; slot < Inventory.SELECTION_SIZE && empty < 0; slot++) {
            if (inv.getItem(slot).isEmpty()) {
                empty = slot;
            }
        }
        int food = bestFood(inv, Inventory.SELECTION_SIZE, Inventory.INVENTORY_SIZE);
        if (empty < 0 || food < 0) {
            return -1;
        }
        client.gameMode.handleContainerInput(player.inventoryMenu.containerId, food, empty, ContainerInput.SWAP, player);
        return empty;
    }

    /** No harmful/neutral effects, no teleporting, no suspicious stew, no golden apples. */
    private static boolean isSafe(ItemStack stack) {
        if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.SUSPICIOUS_STEW)) {
            return false;
        }
        Consumable consumable = stack.get(DataComponents.CONSUMABLE);
        if (consumable == null) {
            return false;
        }
        for (ConsumeEffect effect : consumable.onConsumeEffects()) {
            if (effect instanceof TeleportRandomlyConsumeEffect) {
                return false;
            }
            if (effect instanceof ApplyStatusEffectsConsumeEffect apply) {
                for (MobEffectInstance instance : apply.effects()) {
                    if (!instance.getEffect().value().isBeneficial()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static void select(LocalPlayer player, int slot) {
        player.getInventory().setSelectedSlot(slot);
        player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private static void overlay(String key, Object... args) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key, args));
        }
    }
}
