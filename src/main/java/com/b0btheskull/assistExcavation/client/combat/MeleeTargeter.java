package com.b0btheskull.assistExcavation.client.combat;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Shared melee behaviour: pick a target, turn toward it at a capped rate, and swing on a fully
 * charged attack meter.
 *
 * <p>Generalised out of the Auto-Repair silverfish code once strip-mining needed the same thing.
 * Callers supply the filter — silverfish for a repair session, hostiles for corridor defence — so
 * the aiming and cadence live in exactly one place.
 */
@Environment(EnvType.CLIENT)
public final class MeleeTargeter {
    private static final Minecraft client = Minecraft.getInstance();

    /** Max degrees of view rotation per tick while homing in on a target. */
    private static final float MAX_TURN_PER_TICK = 22.0f;
    /** Aim must be within this many degrees of the target before we swing. */
    private static final float AIM_TOLERANCE_DEG = 12.0f;
    /** Fallback interaction range if the attribute is unavailable. */
    private static final double FALLBACK_RANGE = 3.0;

    private MeleeTargeter() {
    }

    /** Nearest living entity matching {@code filter} inside attack range, or null. */
    public static LivingEntity findTarget(LocalPlayer player, Predicate<LivingEntity> filter) {
        if (client.level == null) {
            return null;
        }
        double range = attackRange(player);
        Vec3 eye = player.getEyePosition();
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (LivingEntity entity : client.level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(range), e -> e.isAlive() && filter.test(e))) {
            double distSq = entity.getBoundingBox().distanceToSqr(eye);
            if (distSq <= range * range && distSq < bestDistSq) {
                bestDistSq = distSq;
                best = entity;
            }
        }
        return best;
    }

    /**
     * Step the player's view toward {@code target} by at most {@link #MAX_TURN_PER_TICK}.
     * Returns true once the view is pointed close enough to swing.
     */
    public static boolean aimAt(LocalPlayer player, LivingEntity target) {
        Vec3 eye = player.getEyePosition();
        Vec3 aim = target.getBoundingBox().getCenter();
        double dx = aim.x - eye.x;
        double dy = aim.y - eye.y;
        double dz = aim.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float wantYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float wantPitch = (float) (-(Mth.atan2(dy, horizontal) * (180.0 / Math.PI)));

        float yawDelta = Mth.wrapDegrees(wantYaw - player.getYRot());
        float pitchDelta = Mth.wrapDegrees(wantPitch - player.getXRot());

        player.setYRot(player.getYRot() + Mth.clamp(yawDelta, -MAX_TURN_PER_TICK, MAX_TURN_PER_TICK));
        player.setXRot(Mth.clamp(player.getXRot()
                + Mth.clamp(pitchDelta, -MAX_TURN_PER_TICK, MAX_TURN_PER_TICK), -90.0f, 90.0f));

        return Math.abs(yawDelta) <= AIM_TOLERANCE_DEG && Math.abs(pitchDelta) <= AIM_TOLERANCE_DEG;
    }

    /** True when the attack-strength meter is fully charged (a full-damage hit). */
    public static boolean swingReady(LocalPlayer player) {
        return player.getAttackStrengthScale(0.0f) >= 1.0f;
    }

    /**
     * Whether swinging right now would sweep into something the caller wants to protect.
     *
     * <p>A fully charged sword swing while standing still triggers vanilla's sweeping attack, which
     * damages everything in a flat box around the target. Only swords sweep, so a pickaxe or axe in
     * hand can never cause this and the check short-circuits.
     *
     * @param protectedFilter entities that must not be caught in the sweep
     */
    public static boolean sweepWouldHit(LocalPlayer player, LivingEntity target,
                                        Predicate<LivingEntity> protectedFilter) {
        if (!player.getMainHandItem().is(ItemTags.SWORDS) || client.level == null) {
            return false;
        }
        // Vanilla's sweep volume: the target's box widened horizontally, barely extended vertically.
        for (LivingEntity nearby : client.level.getEntitiesOfClass(LivingEntity.class,
                target.getBoundingBox().inflate(1.0, 0.25, 1.0),
                e -> e.isAlive() && e != player && e != target && protectedFilter.test(e))) {
            if (nearby != null) {
                return true;
            }
        }
        return false;
    }

    /** Land one attack on the target. */
    public static void attack(LocalPlayer player, LivingEntity target) {
        if (client.gameMode == null) {
            return;
        }
        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
    }

    /** Main-hand attack damage contributed by an item's attribute modifiers (0 for non-weapons). */
    public static double attackDamage(ItemStack stack) {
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

    /** Hotbar slot with the highest attack damage, or -1 when nothing in the hotbar is a weapon. */
    public static int bestWeaponSlot(Inventory inv) {
        int best = -1;
        double bestDamage = 0.0;
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            double damage = attackDamage(inv.getItem(slot));
            if (damage > bestDamage) {
                bestDamage = damage;
                best = slot;
            }
        }
        return best;
    }

    /** The player's real entity-interaction range, so we never swing further than the server allows. */
    public static double attackRange(LocalPlayer player) {
        try {
            return player.entityInteractionRange();
        } catch (Throwable ignored) {
            return FALLBACK_RANGE;
        }
    }
}
