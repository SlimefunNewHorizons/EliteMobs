package com.magmaguy.elitemobs.integrations.drakes;

import com.magmaguy.elitemobs.api.EliteMobDeathEvent;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Drops occasional balanced mid-tier Slimefun materials/machines from EliteMobs
 * in Slimefun-enabled worlds, strictly excluding Clasico/Towny/Lobby and blocking
 * OP items such as Ventus generators.
 */
final class DrakesSlimefunLootListener implements Listener {

    private final JavaPlugin plugin;
    private boolean enabled = true;
    private double naturalChance = 0.08;
    private double bossChance = 0.35;
    private int maxDrops = 1;
    private Set<String> excludedWorldPrefixes = Set.of("clasico", "towny", "spawnwarps", "lobby", "apuestas", "casino", "mvgam", "feria", "salondejuegos");
    private Set<String> blockedPatterns = Set.of("VENTUS", "INFINITY", "QUANTUM", "SOLAR_GENERATOR_4", "ENERGIZED_CAPACITOR", "REINFORCED_ALLOY", "VOID_BIT", "NETHER_STAR");
    private List<String> itemPool = List.of();
    private Method getByIdMethod;
    private Method getItemMethod;

    DrakesSlimefunLootListener(JavaPlugin plugin) {
        this.plugin = plugin;
        loadConfig();
        initReflection();
    }

    // Package-private for unit tests
    DrakesSlimefunLootListener() {
        this.plugin = null;
    }

    void loadConfig() {
        if (plugin == null) return;
        File file = new File(plugin.getDataFolder(), "drakes-integration.yml");
        if (!file.exists()) {
            plugin.saveResource("drakes-integration.yml", false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("slimefun-loot");
        if (section == null) {
            enabled = false;
            return;
        }
        enabled = section.getBoolean("enabled", true);
        naturalChance = clamp(section.getDouble("natural-elite-chance", 0.08), 0.0, 1.0);
        bossChance = clamp(section.getDouble("boss-chance", 0.35), 0.0, 1.0);
        maxDrops = Math.max(1, Math.min(3, section.getInt("max-drops-per-kill", 1)));
        List<String> excluded = section.getStringList("excluded-world-prefixes");
        if (!excluded.isEmpty()) {
            excludedWorldPrefixes = excluded.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toLowerCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
        }
        List<String> patterns = section.getStringList("blocked-patterns");
        if (!patterns.isEmpty()) {
            blockedPatterns = patterns.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
        }
        itemPool = section.getStringList("items").stream()
                .filter(this::isAllowedItemId)
                .toList();
    }

    private void initReflection() {
        try {
            Class<?> sfItemClass = Class.forName("io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem");
            getByIdMethod = sfItemClass.getMethod("getById", String.class);
            getItemMethod = sfItemClass.getMethod("getItem");
        } catch (Throwable ignored) {
            getByIdMethod = null;
            getItemMethod = null;
        }
    }

    boolean isAllowedWorld(String worldName) {
        if (worldName == null || worldName.isBlank()) return false;
        String lower = worldName.trim().toLowerCase(Locale.ROOT);
        for (String excluded : excludedWorldPrefixes) {
            if (lower.startsWith(excluded)) return false;
        }
        return true;
    }

    boolean isAllowedItemId(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        String upper = itemId.trim().toUpperCase(Locale.ROOT);
        for (String pattern : blockedPatterns) {
            if (upper.contains(pattern)) return false;
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEliteDeath(EliteMobDeathEvent event) {
        if (!enabled || itemPool.isEmpty() || getByIdMethod == null || getItemMethod == null) return;
        if (event.getEntity() == null || event.getEntity().getWorld() == null) return;
        String worldName = event.getEntity().getWorld().getName();
        if (!isAllowedWorld(worldName) || !DrakesModalityFilter.isSpawnCapable(worldName)) return;

        boolean isCustomBoss = event.getEliteEntity() != null
                && event.getEliteEntity().getClass().getSimpleName().toLowerCase(Locale.ROOT).contains("customboss");
        double chance = isCustomBoss ? bossChance : naturalChance;
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (rng.nextDouble() > chance) return;

        Location loc = event.getEntity().getLocation();
        int count = maxDrops <= 1 ? 1 : 1 + rng.nextInt(maxDrops);
        for (int i = 0; i < count; i++) {
            String pickedId = itemPool.get(rng.nextInt(itemPool.size()));
            if (!isAllowedItemId(pickedId)) continue;
            ItemStack item = resolveSlimefunItem(pickedId);
            if (item != null) {
                loc.getWorld().dropItemNaturally(loc, item);
            }
        }
    }

    private ItemStack resolveSlimefunItem(String id) {
        try {
            Object sfItem = getByIdMethod.invoke(null, id);
            if (sfItem == null) return null;
            Object stack = getItemMethod.invoke(sfItem);
            return (stack instanceof ItemStack is) ? is.clone() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
