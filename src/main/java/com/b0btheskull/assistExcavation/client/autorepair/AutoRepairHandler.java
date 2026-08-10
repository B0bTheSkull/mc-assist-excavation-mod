package com.b0btheskull.assistExcavation.client.autorepair;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.combat.MeleeTargeter;

/**
 * Auto-Repair controller. While armed (keybind / config), it watches for Mending tools worn past
 * the configured threshold, then runs a repair session at a silverfish farm: the worn tool goes
 * into the offhand, the best hotbar weapon into the main hand, and the player swings until every
 * damaged Mending tool is topped off.
 *
 * <p>Assumes the player is already standing at the farm — there is no pathing. While a session
 * runs the reach-based miner is suspended (see ExcavationHandler), and the offhand is owned by
 * {@link OffhandStash}, which guarantees the original offhand item comes back.
 */
@Environment(EnvType.CLIENT)
public final class AutoRepairHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    /** Damage band (as a fraction of the best weapon) inside which we prefer a non-Mending weapon. */
    private static final double NON_MENDING_DAMAGE_BAND = 0.75;

    private enum State { IDLE, ARMING, SWINGING, CYCLING, RESTORING }

    private static State state = State.IDLE;
    private static int originalSelectedSlot = -1;
    private static int noTargetTicks = 0;
    private static String pendingReasonKey = null;

    private AutoRepairHandler() {
    }

    /** Whether a repair session is running. Read by ExcavationHandler (to suspend) and StatsHud. */
    public static boolean isEngaged() {
        return state != State.IDLE;
    }

    /** Mending tools still below the engage threshold — for the HUD. */
    public static int remainingToolCount() {
        LocalPlayer player = client.player;
        return player == null ? 0 : MendingScanner.countDamaged(player.getInventory());
    }

    /** Arm/disarm from the keybind. Disarming mid-session restores your hands first. */
    public static void requestToggle() {
        boolean now = !Common.isAutoRepairEnabled();
        Common.setAutoRepairEnabled(now);
        if (!now && isEngaged()) {
            beginRestore("message.assist-excavation.autorepair.stopped.manual");
        }
        overlayToggle(now);
        LOGGER.info("Auto-Repair {}", now ? "armed" : "disarmed");
    }

    /** Per-tick driver. Registered on END_CLIENT_TICK BEFORE the excavation tick. */
    public static void tick() {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            // World or player is gone; the inventory went with it, so drop bookkeeping silently.
            OffhandStash.forget();
            state = State.IDLE;
            originalSelectedSlot = -1;
            return;
        }
        if (!Common.isAutoRepairEnabled()) {
            if (isEngaged() && state != State.RESTORING) {
                beginRestore("message.assist-excavation.autorepair.stopped.manual");
            }
            if (state != State.RESTORING) {
                return;
            }
        }
        if (player.isDeadOrDying() && isEngaged()) {
            // Items scatter on death; there is nothing left to put back.
            OffhandStash.forget();
            state = State.IDLE;
            originalSelectedSlot = -1;
            return;
        }

        switch (state) {
            case IDLE -> tickIdle(player);
            case ARMING -> tickArming(player);
            case SWINGING -> tickSwinging(player);
            case CYCLING -> tickCycling(player);
            case RESTORING -> tickRestoring(player);
        }
    }

    /** Watch for a Mending tool worn past the threshold. */
    private static void tickIdle(LocalPlayer player) {
        if (MendingScanner.findWorstDamaged(player.getInventory(), -1) >= 0) {
            state = State.ARMING;
        }
    }

    /** Take over the offhand and main hand, then start swinging. */
    private static void tickArming(LocalPlayer player) {
        if (!OffhandStash.canOperate(player)) {
            return; // a screen is open; try again next tick
        }
        int worst = MendingScanner.findWorstDamaged(player.getInventory(), -1);
        if (worst < 0) {
            state = State.IDLE;
            return;
        }
        if (!OffhandStash.stashOffhand(player)) {
            // Offhand occupied and the inventory is full — nowhere safe to park it.
            Common.setAutoRepairEnabled(false);
            state = State.IDLE;
            overlay("message.assist-excavation.autorepair.no_space");
            LOGGER.info("Auto-Repair disarmed: no free slot to stash the offhand item");
            return;
        }
        if (!OffhandStash.putToolInOffhand(player, worst)) {
            return; // retry next tick; the stash already succeeded and is tracked
        }
        originalSelectedSlot = player.getInventory().getSelectedSlot();
        selectWeapon(player);
        noTargetTicks = 0;
        state = State.SWINGING;
        overlay("message.assist-excavation.autorepair.started");
        LOGGER.info("Auto-Repair engaged: repairing tool from slot {}", worst);
    }

    /** Aim and swing until the offhand tool is topped off, or a guard trips. */
    private static void tickSwinging(LocalPlayer player) {
        if (player.getHealth() <= Common.getAutoRepairHealthFloor()) {
            beginRestore("message.assist-excavation.autorepair.stopped.health");
            return;
        }
        if (MendingScanner.isToppedOff(player.getOffhandItem())) {
            state = State.CYCLING;
            return;
        }

        LivingEntity target = MeleeTargeter.findTarget(player, e -> e instanceof Silverfish);
        if (target == null) {
            if (++noTargetTicks >= Common.getAutoRepairNoTargetSeconds() * 20) {
                beginRestore("message.assist-excavation.autorepair.stopped.no_targets");
            }
            return;
        }
        noTargetTicks = 0;

        // Belt and braces: weapon selection already avoids swords, but a hotbar holding nothing
        // else falls back to one — and then a sweep would kill the farm's producer mobs.
        if (MeleeTargeter.aimAt(player, target) && MeleeTargeter.swingReady(player)
                && !MeleeTargeter.sweepWouldHit(player, target, e -> !(e instanceof Silverfish))) {
            MeleeTargeter.attack(player, target);
        }
    }

    /** Swap the finished tool out and the next damaged one in; finish when none are left. */
    private static void tickCycling(LocalPlayer player) {
        if (!OffhandStash.returnToolFromOffhand(player)) {
            return; // retry next tick
        }
        int next = MendingScanner.findWorstDamaged(player.getInventory(), -1);
        if (next < 0) {
            beginRestore("message.assist-excavation.autorepair.done");
            return;
        }
        if (OffhandStash.putToolInOffhand(player, next)) {
            noTargetTicks = 0;
            state = State.SWINGING;
        }
    }

    /** Put the offhand item and selected slot back; retried each tick until it sticks. */
    private static void tickRestoring(LocalPlayer player) {
        if (!OffhandStash.returnToolFromOffhand(player)) {
            return;
        }
        if (!OffhandStash.restoreStash(player)) {
            return;
        }
        if (!OffhandStash.isClear()) {
            return;
        }
        if (originalSelectedSlot >= 0 && originalSelectedSlot < Inventory.SELECTION_SIZE) {
            player.getInventory().setSelectedSlot(originalSelectedSlot);
            player.connection.send(new ServerboundSetCarriedItemPacket(originalSelectedSlot));
        }
        originalSelectedSlot = -1;
        noTargetTicks = 0;
        state = State.IDLE;
        if (pendingReasonKey != null) {
            overlay(pendingReasonKey);
            LOGGER.info("Auto-Repair disengaged: {}", pendingReasonKey);
            pendingReasonKey = null;
        }
    }

    /** Enter RESTORING, remembering why so the message fires once the hands are actually back. */
    private static void beginRestore(String reasonKey) {
        pendingReasonKey = reasonKey;
        state = State.RESTORING;
    }

    /**
     * Switch to the best hotbar weapon. With "prefer non-Mending" on, a weapon without Mending
     * wins as long as it stays within {@link #NON_MENDING_DAMAGE_BAND} of the best overall — a
     * Mending weapon in the main hand would otherwise absorb roughly half of every XP orb that
     * should be repairing the pickaxe.
     *
     * <p>With "avoid sweep" on (the default), swords are excluded outright. A fully-charged sword
     * swing while standing still is exactly the vanilla sweeping-attack condition, which damages
     * everything within a block of the target — at a silverfish farm that means killing the
     * armadillos producing the silverfish. Axes and picks do not sweep.
     */
    private static void selectWeapon(LocalPlayer player) {
        Inventory inv = player.getInventory();
        double bestOverall = -1.0;
        int bestOverallSlot = -1;
        double bestPlain = -1.0;
        int bestPlainSlot = -1;

        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (Common.isAutoRepairAvoidSweep() && stack.is(ItemTags.SWORDS)) {
                continue; // a sword's sweep would hit whatever is standing near the target
            }
            double damage = attackDamage(stack);
            if (damage > bestOverall) {
                bestOverall = damage;
                bestOverallSlot = slot;
            }
            if (!MendingScanner.hasMending(stack) && damage > bestPlain) {
                bestPlain = damage;
                bestPlainSlot = slot;
            }
        }

        // Every hotbar item was excluded (an all-swords hotbar): keep the current hand rather than
        // stand there unable to swing at all.
        int chosen = bestOverallSlot;
        if (Common.isAutoRepairPreferNonMending() && bestPlainSlot >= 0
                && bestPlain >= bestOverall * NON_MENDING_DAMAGE_BAND) {
            chosen = bestPlainSlot;
        }
        if (chosen >= 0 && chosen != inv.getSelectedSlot()) {
            inv.setSelectedSlot(chosen);
            player.connection.send(new ServerboundSetCarriedItemPacket(chosen));
        }
    }

    /** Main-hand attack damage contributed by an item's attribute modifiers (0 for non-weapons). */
    private static double attackDamage(ItemStack stack) {
        ItemAttributeModifiers modifiers = stack.getOrDefault(
                DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double total = 0.0;
        for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
            if (entry.attribute().equals(Attributes.ATTACK_DAMAGE)
                    && entry.slot().test(EquipmentSlot.MAINHAND)) {
                total += entry.modifier().amount();
            }
        }
        return total;
    }

    private static void overlay(String key) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key));
        }
    }

    private static void overlayToggle(boolean on) {
        if (client.player != null) {
            client.player.sendOverlayMessage(
                    Component.translatable("message.assist-excavation.autorepair.toggle",
                            Component.translatable(on ? "message.assist-excavation.enabled"
                                    : "message.assist-excavation.disabled")));
        }
    }
}
