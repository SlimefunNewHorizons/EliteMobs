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
 * - lockedBlockedPrefixes: always denied (Clasico stays 100% vanilla, Lobby/Gambling clean).
 * - optInPrefixes: denied by default, allowed inside player-owned zones that opt in.
 * - allowedPrefixes: allowed by default (Survival SF, boss arenas, instanced dungeons).
 */
public final class DrakesModalityFilter {

    public enum WorldMode {
        ALLOWED_DEFAULT,
        OPT_IN_ONLY,
        LOCKED_BLOCKED
    }

    private static final Set<String> DEFAULT_ALLOWED = Set.of(
            "world", "boss_arena", "drakes_bosses", "em_"
    );
    private static final Set<String> DEFAULT_OPT_IN = Set.of(
            "bskyblock", "aoneblock", "oneblock", "onechunk", "towny"
    );
    private static final Set<String> DEFAULT_LOCKED_BLOCKED = Set.of(
            "clasico", "spawnwarps", "lobby", "apuestas", "casino", "mvgam", "feria", "salondejuegos"
    );

    private static volatile boolean enabled = true;
    private static volatile boolean disableItemPowersInBlockedWorlds = true;
    private static volatile String bypassPermission = "elitemobs.drakes.bypass";
    private static volatile Set<String> allowedPrefixes = DEFAULT_ALLOWED;
    private static volatile Set<String> optInPrefixes = DEFAULT_OPT_IN;
    private static volatile Set<String> lockedBlockedPrefixes = DEFAULT_LOCKED_BLOCKED;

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
        List<String> locked = section.getStringList("locked-blocked-world-prefixes");
        if (locked.isEmpty()) {
            locked = section.getStringList("blocked-world-prefixes");
        }
        configure(
                section.getBoolean("enabled", true),
                section.getBoolean("disable-item-powers-in-blocked-worlds", true),
                section.getString("bypass-permission", "elitemobs.drakes.bypass"),
                section.getStringList("allowed-world-prefixes"),
                section.getStringList("opt-in-world-prefixes"),
                locked
        );
    }

    static void configure(boolean isEnabled,
                          boolean disablePowers,
                          String bypassPerm,
                          List<String> allowed,
                          List<String> optIn,
                          List<String> lockedBlocked) {
        enabled = isEnabled;
        disableItemPowersInBlockedWorlds = disablePowers;
        bypassPermission = (bypassPerm == null || bypassPerm.isBlank()) ? "elitemobs.drakes.bypass" : bypassPerm.trim();
        allowedPrefixes = (allowed == null || allowed.isEmpty()) ? DEFAULT_ALLOWED : normalize(allowed);
        optInPrefixes = (optIn == null || optIn.isEmpty()) ? DEFAULT_OPT_IN : normalize(optIn);
        lockedBlockedPrefixes = (lockedBlocked == null || lockedBlocked.isEmpty()) ? DEFAULT_LOCKED_BLOCKED : normalize(lockedBlocked);
    }

    static void resetDefaults() {
        enabled = true;
        disableItemPowersInBlockedWorlds = true;
        bypassPermission = "elitemobs.drakes.bypass";
        allowedPrefixes = DEFAULT_ALLOWED;
        optInPrefixes = DEFAULT_OPT_IN;
        lockedBlockedPrefixes = DEFAULT_LOCKED_BLOCKED;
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

    public static WorldMode modeOf(String worldName) {
        if (!enabled) return WorldMode.ALLOWED_DEFAULT;
        if (worldName == null || worldName.isBlank()) return WorldMode.LOCKED_BLOCKED;
        String lower = worldName.trim().toLowerCase(Locale.ROOT);
        for (String blocked : lockedBlockedPrefixes) {
            if (lower.startsWith(blocked)) return WorldMode.LOCKED_BLOCKED;
        }
        for (String optIn : optInPrefixes) {
            if (lower.startsWith(optIn)) return WorldMode.OPT_IN_ONLY;
        }
        for (String allowed : allowedPrefixes) {
            if (lower.startsWith(allowed)) return WorldMode.ALLOWED_DEFAULT;
        }
        return WorldMode.LOCKED_BLOCKED;
    }

    public static boolean isWorldAllowed(String worldName) {
        return modeOf(worldName) == WorldMode.ALLOWED_DEFAULT;
    }

    /** Elites can exist here, by default or through a zone opt-in; the zone decides per spawn. */
    public static boolean isSpawnCapable(String worldName) {
        return modeOf(worldName) != WorldMode.LOCKED_BLOCKED;
    }

    public static boolean isMenuAllowed(String worldName) {
        WorldMode mode = modeOf(worldName);
        return mode == WorldMode.ALLOWED_DEFAULT || mode == WorldMode.OPT_IN_ONLY;
    }

    private static Set<String> normalize(List<String> list) {
        return list.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
