package com.b0btheskull.assistExcavation.client.stripmine;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.combat.MeleeTargeter;

/**
 * Fights off the ordinary mob traffic an unattended corridor attracts, so a single wandering zombie
 * doesn't end an eight-hour run twenty minutes in.
 *
 * <p>The corridor's held item is usually a pickaxe, which cannot sweep — but the miner's tool
 * switch will pick a sword for the odd block where one is fastest, so the swing is skipped when a
 * sweep would catch a passive mob. Underground that is rare; near your own animals it is not.
 *
 * <p>Creepers are deliberately excluded. Meleeing one in a 1×2 corridor is the most reliable way to
 * lose both the run and the inventory, and it blows the tunnel open into whatever is behind it, so
 * a creeper in range ends the run instead of starting a fight.
 */
@Environment(EnvType.CLIENT)
public final class CorridorDefender {
    private static final Minecraft client = Minecraft.getInstance();

    private CorridorDefender() {
    }

    /** Result of a defence tick, so the caller knows whether to keep walking. */
    public enum Result {
        /** Nothing hostile in reach; carry on mining. */
        CLEAR,
        /** Swinging at something; hold position this tick. */
        FIGHTING,
        /** A creeper is close — stop the run rather than fight it. */
        CREEPER
    }

    /**
     * Deal with whatever hostile is nearest. Called before movement each tick, so a fight always
     * takes precedence over walking further into it.
     */
    public static Result defend(LocalPlayer player) {
        if (client.level == null) {
            return Result.CLEAR;
        }
        if (creeperNearby(player)) {
            return Result.CREEPER;
        }

        LivingEntity target = MeleeTargeter.findTarget(player,
                e -> e instanceof Enemy && !(e instanceof Creeper));
        if (target == null) {
            return Result.CLEAR;
        }
        if (MeleeTargeter.aimAt(player, target) && MeleeTargeter.swingReady(player)
                && !MeleeTargeter.sweepWouldHit(player, target, e -> !(e instanceof Enemy))) {
            MeleeTargeter.attack(player, target);
        }
        // Hold position either way: still fighting, even on a tick where the swing was skipped.
        return Result.FIGHTING;
    }

    /**
     * A creeper within the configured mob radius — checked well beyond melee range, since the point
     * is to stop before it is close enough to matter.
     */
    private static boolean creeperNearby(LocalPlayer player) {
        int radius = Common.getStripMobRadius();
        if (radius <= 0 || client.level == null) {
            return false;
        }
        return !client.level.getEntitiesOfClass(Creeper.class,
                player.getBoundingBox().inflate(radius), LivingEntity::isAlive).isEmpty();
    }
}
