package com.magmaguy.elitemobs.integrations.drakes;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Enforces DrakesCraft per-modality world isolation for EliteMobs.
 * Explicitly denied modalities (Clasico, Towny, Lobby, SkyBlock, OneBlock, OneChunk,
 * Gambling) always take precedence over allowed prefixes.
 */
public final class DrakesModalityFilter {

    private static final Set<String> DEFAULT_ALLOWED = Set.of(
            "world", "boss_arena", "drakes_bosses", "em_"
    );
    private static final Set<String> DEFAULT_BLOCKED = Set.of(
            "clasico", "towny", "spawnwarps", "lobby",
            "bskyblock", "aoneblock", "onechunk", "apuestas", "casino"
    );

    private static volatile boolean enabled = true;
    private static volatile boolean disableItemPowersInBlockedWorlds = true;
    private static volatile String bypassPermission = "elitemobs.drakes.bypass";
    private static volatile Set<String> allowedPrefixes = DEFAULT_ALLOWED;
    private static volatile Set<String> blockedPrefixes = DEFAULT_BLOCKED;

    private DrakesModalityFilter() {
    }

    public static void load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "drakes-integration.yml");
        if (!file.exists()) {
            plugin.saveResource("drakes-integration.yml", false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("modality-filter");
        if (section == null) {
            resetDefaults();
            return;
        }
        configure(
                section.getBoolean("enabled", true),
                section.getBoolean("disable-item-powers-in-blocked-worlds", true),
                section.getString("bypass-permission", "elitemobs.drakes.bypass"),
                section.getStringList("allowed-world-prefixes"),
                section.getStringList("blocked-world-prefixes")
        );
    }

    static void configure(boolean isEnabled,
                          boolean disablePowers,
                          String bypassPerm,
                          List<String> allowed,
                          List<String> blocked) {
        enabled = isEnabled;
        disableItemPowersInBlockedWorlds = disablePowers;
        bypassPermission = (bypassPerm == null || bypassPerm.isBlank()) ? "elitemobs.drakes.bypass" : bypassPerm.trim();
        allowedPrefixes = (allowed == null || allowed.isEmpty()) ? DEFAULT_ALLOWED : normalize(allowed);
        blockedPrefixes = (blocked == null || blocked.isEmpty()) ? DEFAULT_BLOCKED : normalize(blocked);
    }

    static void resetDefaults() {
        enabled = true;
        disableItemPowersInBlockedWorlds = true;
        bypassPermission = "elitemobs.drakes.bypass";
        allowedPrefixes = DEFAULT_ALLOWED;
        blockedPrefixes = DEFAULT_BLOCKED;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static boolean disableItemPowersInBlockedWorlds() {
        return enabled && disableItemPowersInBlockedWorlds;
    }

    public static String bypassPermission() {
        return bypassPermission;
    }

    public static boolean isWorldAllowed(String worldName) {
        if (!enabled) return true;
        if (worldName == null || worldName.isBlank()) return false;
        String lower = worldName.trim().toLowerCase(Locale.ROOT);
        for (String blocked : blockedPrefixes) {
            if (lower.startsWith(blocked)) return false;
        }
        for (String allowed : allowedPrefixes) {
            if (lower.startsWith(allowed)) return true;
        }
        return false;
    }

    private static Set<String> normalize(List<String> list) {
        return list.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
