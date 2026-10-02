package com.b0btheskull.assistExcavation.client.sustain;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Inventory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.combat.MeleeTargeter;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Fights off hostiles that come for the player during a Baritone run, with the best hotbar weapon.
 *
 * <p>A threat is a hostile within the defence radius that the player can actually see — a mob in a
 * cave under the player's feet can be well inside melee distance, and without the sight check a run
 * would stand there swinging at the ground. In reach it is aimed at and hit on a full attack charge
 * (never when a sword sweep would catch a passive mob or a player). Out of reach, the player faces
 * it while it closes in — but one that never comes (a skeleton shooting from a ledge, a mob across a
 * ravine) is ignored for a while after a few seconds, so the run goes back to work. A mob that has
 * been fought for a long time without dying is given up on outright. There is no chasing: walking
 * after a mob is how an unattended run ends up in lava.
 *
 * <p>Left alone: wardens and creakings (hitting them doesn't help), and neutral mobs such as
 * zombified piglins unless provoked — for an enderman, once it's angry.
 */
@Environment(EnvType.CLIENT)
final class RunDefender {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    /** Ticks to wait for an out-of-reach threat to close in before ignoring it. */
    private static final int WAIT_TICKS = 60;
    /** Ticks spent on one mob in reach before giving up on it (it isn't dying: a wall, armour, lag). */
    private static final int FIGHT_CAP_TICKS = 300;
    /** How long an ignored or given-up mob stays that way. */
    private static final int IGNORE_TICKS = 600;
    /** How often the "defending" overlay is re-sent, so the reason for the pause stays on screen. */
    private static final int OVERLAY_REFRESH_TICKS = 40;

    private static boolean fighting = false;
    private static int previousSlot = -1;
    private static int waitTicks = 0;
    private static int targetId = -1;
    private static int targetTicks = 0;
    private static int overlayTicks = 0;
    private static long clock = 0;
    // Out of reach for too long: not waited for, but still hit if it walks into reach.
    private static final Map<Integer, Long> ignoredUntil = new HashMap<>();
    // Fought too long without dying: left alone entirely.
    private static final Map<Integer, Long> givenUpUntil = new HashMap<>();

    private RunDefender() {
    }

    static boolean isFighting() {
        return fighting;
    }

    /** Advance the ignore timers. Called once per tick while automation runs. */
    static void clockTick() {
        clock++;
        ignoredUntil.values().removeIf(until -> until <= clock);
        givenUpUntil.values().removeIf(until -> until <= clock);
    }

    /** Start a fight if a threat is near: switch to the best weapon. Returns false when there is none. */
    static boolean begin(LocalPlayer player) {
        LivingEntity threat = nearestThreat(player);
        if (threat == null) {
            return false;
        }
        Inventory inv = player.getInventory();
        previousSlot = inv.getSelectedSlot();
        int weapon = MeleeTargeter.bestWeaponSlot(inv);
        if (weapon >= 0 && weapon != previousSlot) {
            select(player, weapon);
        }
        fighting = true;
        waitTicks = 0;
        targetId = -1;
        targetTicks = 0;
        overlayTicks = 0;
        LOGGER.info("Run defence: pausing for {} at {} ({} blocks away)", threat.getName().getString(),
                threat.blockPosition(), String.format(java.util.Locale.ROOT, "%.1f", Math.sqrt(threat.distanceToSqr(player))));
        return true;
    }

    /** One tick of fighting. Returns false once nothing is left to fight (the slot is already restored). */
    static boolean tick(LocalPlayer player) {
        if (!fighting) {
            return false;
        }
        LivingEntity target = MeleeTargeter.findTarget(player, inReachFilter(player));
        if (target != null) {
            waitTicks = 0;
            if (target.getId() != targetId) {
                targetId = target.getId();
                targetTicks = 0;
            }
            if (++targetTicks >= FIGHT_CAP_TICKS) {
                givenUpUntil.put(target.getId(), clock + IGNORE_TICKS);
                LOGGER.info("Run defence: giving up on {} at {} after {}s", target.getName().getString(),
                        target.blockPosition(), FIGHT_CAP_TICKS / 20);
                targetId = -1;
                targetTicks = 0;
                return true;
            }
            refreshOverlay(target);
            if (MeleeTargeter.aimAt(player, target) && MeleeTargeter.swingReady(player)
                    && !MeleeTargeter.sweepWouldHit(player, target, e -> !(e instanceof Enemy))) {
                MeleeTargeter.attack(player, target);
            }
            return true;
        }
        LivingEntity threat = nearestThreat(player);
        if (threat == null) {
            finish(player);
            return false;
        }
        refreshOverlay(threat);
        MeleeTargeter.aimAt(player, threat);
        if (++waitTicks >= WAIT_TICKS) {
            ignoredUntil.put(threat.getId(), clock + IGNORE_TICKS);
            LOGGER.info("Run defence: {} at {} never came into reach, ignoring it", threat.getName().getString(),
                    threat.blockPosition());
            waitTicks = 0;
        }
        return true;
    }

    /** End the fight and put the held slot back. */
    static void finish(LocalPlayer player) {
        if (!fighting) {
            return;
        }
        if (player != null && previousSlot >= 0 && previousSlot < Inventory.SELECTION_SIZE
                && player.getInventory().getSelectedSlot() != previousSlot) {
            select(player, previousSlot);
        }
        fighting = false;
        previousSlot = -1;
        waitTicks = 0;
        targetId = -1;
        targetTicks = 0;
    }

    /** A visible threat already inside melee reach — enough to interrupt a meal. */
    static boolean threatInReach(LocalPlayer player) {
        return MeleeTargeter.findTarget(player, inReachFilter(player)) != null;
    }

    /** Threats worth swinging at: visible, and not given up on. */
    private static Predicate<LivingEntity> inReachFilter(LocalPlayer player) {
        return e -> isThreat(e) && !givenUpUntil.containsKey(e.getId()) && player.hasLineOfSight(e);
    }

    /** The nearest visible threat within the defence radius that isn't ignored, or null. */
    private static LivingEntity nearestThreat(LocalPlayer player) {
        if (client.level == null) {
            return null;
        }
        double radius = Common.getRunDefenseRadius();
        LivingEntity best = null;
        double bestDistSq = radius * radius;
        for (LivingEntity e : client.level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(radius), RunDefender::isThreat)) {
            if (ignoredUntil.containsKey(e.getId()) || givenUpUntil.containsKey(e.getId())) {
                continue;
            }
            double distSq = e.distanceToSqr(player);
            if (distSq <= bestDistSq && player.hasLineOfSight(e)) {
                bestDistSq = distSq;
                best = e;
            }
        }
        return best;
    }

    private static boolean isThreat(LivingEntity e) {
        if (!e.isAlive() || !(e instanceof Enemy)) {
            return false;
        }
        if (e instanceof Warden || e instanceof Creaking) {
            return false;
        }
        if (e instanceof EnderMan enderman) {
            return enderman.isCreepy();
        }
        return !(e instanceof NeutralMob);
    }

    /** Keep "Defending against X" on screen for as long as the pause lasts. */
    private static void refreshOverlay(LivingEntity threat) {
        if (overlayTicks-- <= 0) {
            overlayTicks = OVERLAY_REFRESH_TICKS;
            overlay("message.assist-excavation.sustain.defending", threat.getName());
        }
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
