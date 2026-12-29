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
 * Prevents EliteMobs spawns and player commands from leaking into isolated modalities,
 * enforces per-zone opt-in/opt-out toggles, and handles /drakeselite & /em menu.
 */
final class DrakesModalityListener implements Listener {

    private static final Set<String> BLOCKED_COMMANDS = Set.of(
            "/em", "/elitemobs", "/ag", "/adventurersguild", "/elitemobs:em", "/elitemobs:elitemobs"
    );
    private static final Set<String> MENU_COMMANDS = Set.of(
            "/drakeselite", "/elitemenu"
    );

    private final DrakesZoneOptInService optInService;
    private final DrakesEliteMenu eliteMenu;

    DrakesModalityListener(DrakesZoneOptInService optInService, DrakesEliteMenu eliteMenu) {
        this.optInService = optInService;
        this.eliteMenu = eliteMenu;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEliteMobSpawn(EliteMobSpawnEvent event) {
        if (!DrakesModalityFilter.isEnabled()) return;
        if (event.getEntity() == null || event.getEntity().getLocation() == null) return;
        if (!optInService.isSpawnAllowedAt(event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!DrakesModalityFilter.isEnabled()) return;
        Player player = event.getPlayer();
        String raw = event.getMessage();
        if (raw == null || raw.isBlank()) return;
        String[] parts = raw.trim().split("\s+", 3);
        String label = parts[0].toLowerCase(Locale.ROOT);
        String sub = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";

        // Player-facing GUI menu: allowed in Survival SF + opt-in modalities (SkyBlock/OneBlock/OneChunk/Towny), never Clasico.
        if (MENU_COMMANDS.contains(label) || (BLOCKED_COMMANDS.contains(label) && "menu".equals(sub))) {
            event.setCancelled(true);
            eliteMenu.open(player);
            return;
        }

        if (player.hasPermission(DrakesModalityFilter.bypassPermission())) return;
        if (DrakesModalityFilter.isWorldAllowed(player.getWorld().getName())) return;

        if (BLOCKED_COMMANDS.contains(label)) {
            event.setCancelled(true);
            DrakesModalityFilter.WorldMode mode = DrakesModalityFilter.modeOf(player.getWorld().getName());
            if (mode == DrakesModalityFilter.WorldMode.OPT_IN_ONLY) {
                player.sendMessage(ChatColor.DARK_PURPLE + "[EliteMobs] " + ChatColor.GRAY
                        + "Esta modalidad es opcional. Usa " + ChatColor.YELLOW + "/drakeselite"
                        + ChatColor.GRAY + " para activar EliteMobs en tu propia isla/pueblo/proteccion.");
            } else {
                player.sendMessage(ChatColor.RED + "[DrakesCraft] " + ChatColor.GRAY
                        + "EliteMobs esta desactivado en esta modalidad.");
            }
        }
    }
}
