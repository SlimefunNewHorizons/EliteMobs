package com.magmaguy.elitemobs.integrations.drakes;

import com.magmaguy.elitemobs.api.drakes.DrakesEliteMobsBridge;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class DrakesBridgeBootstrap {

    private static DrakesEliteMobsBridgeImpl provider;
    private static DrakesModalityListener modalityListener;
    private static DrakesEliteMenu eliteMenu;
    private static DrakesSlimefunLootListener slimefunLootListener;

    private static DrakesZoneOptInService optInService;

    private DrakesBridgeBootstrap() {
    }

    public static void register(JavaPlugin plugin) {
        shutdown(plugin);
        DrakesBridgeConfig config = DrakesBridgeConfig.load(plugin);
        optInService = new DrakesZoneOptInService(plugin);
        provider = new DrakesEliteMobsBridgeImpl(plugin, config);
        eliteMenu = new DrakesEliteMenu(optInService);
        modalityListener = new DrakesModalityListener(optInService, eliteMenu);
        slimefunLootListener = new DrakesSlimefunLootListener(plugin);

        Bukkit.getServicesManager().register(DrakesEliteMobsBridge.class, provider, plugin, ServicePriority.Normal);
        Bukkit.getPluginManager().registerEvents(provider, plugin);
        Bukkit.getPluginManager().registerEvents(eliteMenu, plugin);
        Bukkit.getPluginManager().registerEvents(modalityListener, plugin);
        Bukkit.getPluginManager().registerEvents(slimefunLootListener, plugin);
        plugin.getLogger().info("[DrakesBridge] " + (config.enabled() ? "enabled" : "disabled by config")
                + " | modalityFilter=" + DrakesModalityFilter.isEnabled()
                + " | optInGui=enabled | slimefunLoot=enabled");
    }

    /** Checked before a natural mob is converted, so a closed zone leaves the vanilla mob untouched. */
    public static boolean spawnAllowedAt(Location location) {
        return optInService == null || !DrakesModalityFilter.isEnabled() || optInService.isSpawnAllowedAt(location);
    }

    public static void shutdown(JavaPlugin plugin) {
        if (provider != null) {
            Bukkit.getServicesManager().unregister(DrakesEliteMobsBridge.class, provider);
            HandlerList.unregisterAll(provider);
            provider = null;
        }
        if (eliteMenu != null) {
            HandlerList.unregisterAll(eliteMenu);
            eliteMenu = null;
        }
        if (modalityListener != null) {
            HandlerList.unregisterAll(modalityListener);
            modalityListener = null;
        }
        if (slimefunLootListener != null) {
            HandlerList.unregisterAll(slimefunLootListener);
            slimefunLootListener = null;
        }
    }
}
