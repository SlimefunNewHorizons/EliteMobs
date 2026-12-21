package com.magmaguy.elitemobs.integrations.drakes;

import com.magmaguy.elitemobs.api.EliteMobSpawnEvent;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Locale;
import java.util.Set;

/**
 * Prevents EliteMobs spawns and player commands from leaking into isolated modalities
 * (Clasico, Towny, Lobby, SkyBlock, OneBlock, OneChunk, Gambling).
 */
final class DrakesModalityListener implements Listener {

    private static final Set<String> BLOCKED_COMMANDS = Set.of(
            "/em", "/elitemobs", "/ag", "/adventurersguild", "/elitemobs:em", "/elitemobs:elitemobs"
    );

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEliteMobSpawn(EliteMobSpawnEvent event) {
        if (!DrakesModalityFilter.isEnabled()) return;
        if (event.getEntity() == null || event.getEntity().getWorld() == null) return;
        String worldName = event.getEntity().getWorld().getName();
        if (!DrakesModalityFilter.isWorldAllowed(worldName)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!DrakesModalityFilter.isEnabled()) return;
        Player player = event.getPlayer();
        if (player.hasPermission(DrakesModalityFilter.bypassPermission())) return;
        if (DrakesModalityFilter.isWorldAllowed(player.getWorld().getName())) return;

        String raw = event.getMessage();
        if (raw == null || raw.isBlank()) return;
        String label = raw.trim().split("\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (BLOCKED_COMMANDS.contains(label)) {
            event.setCancelled(true);
            player.sendMessage(ChatColor.RED + "[DrakesCraft] " + ChatColor.GRAY
                    + "EliteMobs solo esta disponible en Survival Slimefun y sus arenas.");
        }
    }
}
