package com.magmaguy.elitemobs.combatsystem;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/**
 * Records the player behind a hit as the entity's last attacker, as a vanilla melee hit does. Minecraft drops
 * experience only when that record exists, and damage applied straight to health (projectiles on modeled elites,
 * Thorns) never writes it.
 */
public final class KillCredit {
    /** Paper-only; the plugin compiles against Spigot, where kill credit stays as vanilla left it. */
    private static final Method SET_KILLER = findSetKiller();

    private KillCredit() {
    }

    public static void credit(LivingEntity target, Player player) {
        if (SET_KILLER == null || target == null || player == null) return;
        try {
            SET_KILLER.invoke(target, player);
        } catch (ReflectiveOperationException ignored) {
            // Kill credit is a bonus: a hit must land even if the server refuses it.
        }
    }

    private static Method findSetKiller() {
        try {
            return LivingEntity.class.getMethod("setKiller", Player.class);
        } catch (NoSuchMethodException spigot) {
            return null;
        }
    }
}
