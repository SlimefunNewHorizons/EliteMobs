package com.magmaguy.elitemobs.integrations.drakes;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages player-owned zone opt-in/opt-out toggles for EliteMobs spawning.
 * Supports WorldGuard/ProtectionStones, BentoBox (SkyBlock/OneBlock), and Towny via
 * soft reflection so no extra hard plugin dependencies are required.
 */
public final class DrakesZoneOptInService {

    public record ZoneInfo(String key, String label, String provider, boolean playerOwns) {
    }

    private final JavaPlugin plugin;
    private final File storageFile;
    private final Map<String, Boolean> overrides = new ConcurrentHashMap<>();

    public DrakesZoneOptInService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "drakes-zone-optin.yml");
        load();
    }

    // Package-private constructor for unit testing
    DrakesZoneOptInService() {
        this.plugin = null;
        this.storageFile = null;
    }

    public void load() {
        if (storageFile == null || !storageFile.exists()) return;
        overrides.clear();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection section = yaml.getConfigurationSection("zones");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            overrides.put(key.toLowerCase(Locale.ROOT), section.getBoolean(key));
        }
    }

    public void save() {
        if (storageFile == null) return;
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Boolean> entry : overrides.entrySet()) {
            yaml.set("zones." + entry.getKey(), entry.getValue());
        }
        try {
            yaml.save(storageFile);
        } catch (IOException ex) {
            if (plugin != null) {
                plugin.getLogger().warning("[DrakesOptIn] Failed to save drakes-zone-optin.yml: " + ex.getMessage());
            }
        }
    }

    public void setZoneOverride(String zoneKey, boolean enabled) {
        if (zoneKey == null || zoneKey.isBlank()) return;
        overrides.put(zoneKey.trim().toLowerCase(Locale.ROOT), enabled);
        save();
    }

    public Optional<Boolean> getZoneOverride(String zoneKey) {
        if (zoneKey == null || zoneKey.isBlank()) return Optional.empty();
        return Optional.ofNullable(overrides.get(zoneKey.trim().toLowerCase(Locale.ROOT)));
    }

    /** Evaluates whether EliteMobs may spawn at the given world + optional zone key. */
    public boolean isSpawnAllowed(String worldName, String zoneKey) {
        DrakesModalityFilter.WorldMode mode = DrakesModalityFilter.modeOf(worldName);
        if (mode == DrakesModalityFilter.WorldMode.LOCKED_BLOCKED) {
            return false;
        }
        Optional<Boolean> override = getZoneOverride(zoneKey);
        if (override.isPresent()) {
            return override.get();
        }
        return mode == DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT;
    }

    public boolean isSpawnAllowedAt(Location location) {
        if (location == null || location.getWorld() == null) return false;
        String worldName = location.getWorld().getName();
        DrakesModalityFilter.WorldMode mode = DrakesModalityFilter.modeOf(worldName);
        if (mode == DrakesModalityFilter.WorldMode.LOCKED_BLOCKED) {
            return false;
        }
        Optional<ZoneInfo> zone = resolveZone(location, null);
        return isSpawnAllowed(worldName, zone.map(ZoneInfo::key).orElse(null));
    }

    /**
     * Resolves the owning protection/island/town at a location via soft reflection.
     * Checks Towny, BentoBox (SkyBlock/OneBlock), and WorldGuard (ProtectionStones).
     */
    public Optional<ZoneInfo> resolveZone(Location location, Player viewer) {
        if (location == null || location.getWorld() == null) return Optional.empty();
        String worldLower = location.getWorld().getName().toLowerCase(Locale.ROOT);

        if (worldLower.startsWith("towny")) {
            Optional<ZoneInfo> town = resolveTownyZone(location, viewer);
            if (town.isPresent()) return town;
        }
        if (worldLower.startsWith("bskyblock") || worldLower.startsWith("aoneblock")
                || worldLower.startsWith("oneblock") || worldLower.startsWith("onechunk")) {
            Optional<ZoneInfo> island = resolveBentoBoxZone(location, viewer);
            if (island.isPresent()) return island;
        }
        return resolveWorldGuardZone(location, viewer);
    }

    private Optional<ZoneInfo> resolveTownyZone(Location loc, Player viewer) {
        try {
            Class<?> apiClass = Class.forName("com.palmergames.bukkit.towny.TownyAPI");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object town = apiClass.getMethod("getTown", Location.class).invoke(api, loc);
            if (town == null) return Optional.empty();
            String townName = String.valueOf(town.getClass().getMethod("getName").invoke(town));
            boolean owns = false;
            if (viewer != null) {
                Object mayor = town.getClass().getMethod("getMayor").invoke(town);
                if (mayor != null) {
                    Object mayorUuid = mayor.getClass().getMethod("getUUID").invoke(mayor);
                    owns = viewer.getUniqueId().equals(mayorUuid);
                }
            }
            String key = loc.getWorld().getName().toLowerCase(Locale.ROOT) + ":town_" + townName.toLowerCase(Locale.ROOT);
            return Optional.of(new ZoneInfo(key, "Towny: " + townName, "Towny", owns));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    private Optional<ZoneInfo> resolveBentoBoxZone(Location loc, Player viewer) {
        try {
            Class<?> bbClass = Class.forName("world.bentobox.bentobox.BentoBox");
            Object bb = bbClass.getMethod("getInstance").invoke(null);
            Object islandsManager = bbClass.getMethod("getIslands").invoke(bb);
            @SuppressWarnings("unchecked")
            Optional<Object> islandOpt = (Optional<Object>) islandsManager.getClass()
                    .getMethod("getIslandAt", Location.class).invoke(islandsManager, loc);
            if (islandOpt.isEmpty()) return Optional.empty();
            Object island = islandOpt.get();
            String uniqueId = String.valueOf(island.getClass().getMethod("getUniqueId").invoke(island));
            boolean owns = false;
            if (viewer != null) {
                Object ownerUuid = island.getClass().getMethod("getOwner").invoke(island);
                owns = viewer.getUniqueId().equals(ownerUuid);
            }
            String key = loc.getWorld().getName().toLowerCase(Locale.ROOT) + ":island_" + uniqueId.toLowerCase(Locale.ROOT);
            String lower = loc.getWorld().getName().toLowerCase(Locale.ROOT);
            String label = lower.startsWith("onechunk") ? "Isla OneChunk"
                    : lower.contains("oneblock") ? "Isla OneBlock" : "Isla SkyBlock";
            return Optional.of(new ZoneInfo(key, label, "BentoBox", owns));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    private Optional<ZoneInfo> resolveWorldGuardZone(Location loc, Player viewer) {
        try {
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard");
            Object wg = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wgClass.getMethod("getPlatform").invoke(wg);
            Object rc = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object query = rc.getClass().getMethod("createQuery").invoke(rc);
            Class<?> adaptClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Object weLoc = adaptClass.getMethod("adapt", Location.class).invoke(null, loc);
            Method getApplicable = query.getClass().getMethod("getApplicableRegions",
                    Class.forName("com.sk89q.worldedit.util.Location"));
            Object regionSet = getApplicable.invoke(query, weLoc);
            @SuppressWarnings("unchecked")
            Iterable<Object> regions = (Iterable<Object>) regionSet;
            // The player's own region wins in the menu; without a viewer an opted-out region wins.
            ZoneInfo first = null;
            ZoneInfo optedIn = null;
            for (Object region : regions) {
                String id = String.valueOf(region.getClass().getMethod("getId").invoke(region));
                if ("__global__".equalsIgnoreCase(id)) continue;
                boolean owns = false;
                if (viewer != null) {
                    Object owners = region.getClass().getMethod("getOwners").invoke(region);
                    Object contains = owners.getClass().getMethod("contains", UUID.class)
                            .invoke(owners, viewer.getUniqueId());
                    owns = Boolean.TRUE.equals(contains);
                }
                String key = loc.getWorld().getName().toLowerCase(Locale.ROOT) + ":wg_" + id.toLowerCase(Locale.ROOT);
                ZoneInfo zone = new ZoneInfo(key, "Region: " + id, "WorldGuard", owns);
                if (owns) return Optional.of(zone);
                if (first == null) first = zone;
                if (viewer == null) {
                    Optional<Boolean> override = getZoneOverride(key);
                    if (override.isPresent() && !override.get()) return Optional.of(zone);
                    if (override.isPresent() && optedIn == null) optedIn = zone;
                }
            }
            return Optional.ofNullable(optedIn != null ? optedIn : first);
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
