package com.magmaguy.elitemobs.integrations.drakes;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;

/**
 * Installs bundled DrakesCraft custom boss YAML definitions into
 * plugins/EliteMobs/custombosses/ on startup if missing, without overwriting
 * administrator customizations.
 */
public final class DrakesCustomBossPack {

    public static final List<String> BUNDLED_BOSSES = List.of(
            "drakes_chaos.yml",
            "drakes_corrupt.yml",
            "drakes_holy.yml",
            "drakes_old.yml",
            "drakes_prime.yml",
            "drakes_rogue.yml",
            "drakes_zeus.yml",
            "drakes_hades.yml",
            "drakes_poseidon.yml",
            "drakes_ares.yml",
            "drakes_artemisa.yml",
            "drakes_cerbero.yml",
            "drakes_hidra.yml",
            "drakes_tifon.yml",
            "drakes_thor.yml",
            "drakes_odin.yml",
            "drakes_loki.yml",
            "drakes_dragon_ancestral.yml",
            "drakes_coloso_end.yml",
            "drakes_dios_corrupto.yml",
            "drakes_guardian_estelar.yml"
    );

    private DrakesCustomBossPack() {
    }

    public static void installIfMissing(JavaPlugin plugin) {
        File cfgFile = new File(plugin.getDataFolder(), "drakes-integration.yml");
        if (!cfgFile.exists()) {
            plugin.saveResource("drakes-integration.yml", false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cfgFile);
        if (!yaml.getBoolean("drakes-boss-pack.auto-install", true)) {
            return;
        }

        File targetDir = new File(plugin.getDataFolder(), "custombosses");
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            plugin.getLogger().warning("[DrakesBossPack] Could not create custombosses directory.");
            return;
        }

        int installed = 0;
        for (String fileName : BUNDLED_BOSSES) {
            File outFile = new File(targetDir, fileName);
            if (outFile.exists()) continue;
            String resourcePath = "drakes-mobs/custombosses/" + fileName;
            try (InputStream in = plugin.getResource(resourcePath)) {
                if (in == null) {
                    plugin.getLogger().warning("[DrakesBossPack] Missing bundled resource: " + resourcePath);
                    continue;
                }
                Files.copy(in, outFile.toPath());
                installed++;
            } catch (IOException ex) {
                plugin.getLogger().warning("[DrakesBossPack] Failed installing " + fileName + ": " + ex.getMessage());
            }
        }
        if (installed > 0) {
            plugin.getLogger().info("[DrakesBossPack] Installed " + installed + " DrakesCraft custom boss templates.");
        }
    }
}
