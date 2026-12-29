package com.magmaguy.elitemobs.integrations.drakes;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * Controls which standalone EliteMobs subsystems are disabled inside DrakesCraft.
 * Economy, quests, and gambling are disabled by default so they never compete with
 * Dragmas/Vault, Quests, UltimateShop, or Tebex, while arenas and dungeons can remain
 * enabled independently.
 */
public final class DrakesStandaloneModules {

    private static boolean soloMotorDeMobs = true;
    private static boolean arenasYDungeons = true;
    private static boolean cargado = false;

    private DrakesStandaloneModules() {
    }

    public static void load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "drakes-integration.yml");
        if (!file.exists()) {
            plugin.saveResource("drakes-integration.yml", false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        soloMotorDeMobs = yaml.getBoolean("solo-motor-de-mobs", true);
        arenasYDungeons = yaml.getBoolean("habilitar-arenas-y-dungeons", true);
        cargado = true;
    }

    public static boolean soloMotorDeMobs() {
        return !cargado || soloMotorDeMobs;
    }

    public static boolean economiaPropiaActiva() {
        return !soloMotorDeMobs();
    }

    public static boolean misionesPropiasActivas() {
        return !soloMotorDeMobs();
    }

    public static boolean progresionPropiaActiva() {
        return !soloMotorDeMobs();
    }

    public static boolean arenasYDungeonsActivas() {
        return !cargado || arenasYDungeons || !soloMotorDeMobs();
    }
}
