package com.magmaguy.elitemobs.integrations.drakes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrakesModalityFilterTest {

    @AfterEach
    void reset() {
        DrakesModalityFilter.resetDefaults();
    }

    @Test
    void allowsSurvivalAndArenasAndInstancedDungeons() {
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("world"));
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("world_nether"));
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("world_the_end"));
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("boss_arena_1"));
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("drakes_bosses"));
        assertEquals(DrakesModalityFilter.WorldMode.ALLOWED_DEFAULT, DrakesModalityFilter.modeOf("em_the_sewers"));
    }

    @Test
    void treatsSkyblockOneblockOnechunkTownyAsOptIn() {
        assertEquals(DrakesModalityFilter.WorldMode.OPT_IN_ONLY, DrakesModalityFilter.modeOf("bskyblock_world"));
        assertEquals(DrakesModalityFilter.WorldMode.OPT_IN_ONLY, DrakesModalityFilter.modeOf("aoneblock_world"));
        assertEquals(DrakesModalityFilter.WorldMode.OPT_IN_ONLY, DrakesModalityFilter.modeOf("onechunk"));
        assertEquals(DrakesModalityFilter.WorldMode.OPT_IN_ONLY, DrakesModalityFilter.modeOf("towny_world"));
        assertTrue(DrakesModalityFilter.isMenuAllowed("towny_world"));
        assertTrue(DrakesModalityFilter.isMenuAllowed("bskyblock_world"));
    }

    @Test
    void locksClasicoLobbyGamblingClosed() {
        assertEquals(DrakesModalityFilter.WorldMode.LOCKED_BLOCKED, DrakesModalityFilter.modeOf("clasico"));
        assertEquals(DrakesModalityFilter.WorldMode.LOCKED_BLOCKED, DrakesModalityFilter.modeOf("clasico_nether"));
        assertEquals(DrakesModalityFilter.WorldMode.LOCKED_BLOCKED, DrakesModalityFilter.modeOf("spawnwarps"));
        assertEquals(DrakesModalityFilter.WorldMode.LOCKED_BLOCKED, DrakesModalityFilter.modeOf("lobby"));
        assertEquals(DrakesModalityFilter.WorldMode.LOCKED_BLOCKED, DrakesModalityFilter.modeOf("apuestas"));
        assertFalse(DrakesModalityFilter.isMenuAllowed("clasico"));
    }

    @Test
    void optInServiceHonorsLockedAndOverrides() {
        DrakesZoneOptInService service = new DrakesZoneOptInService();
        assertFalse(service.isSpawnAllowed("clasico", "clasico:wg_test"));
        service.setZoneOverride("clasico:wg_test", true);
        assertFalse(service.isSpawnAllowed("clasico", "clasico:wg_test"));

        assertFalse(service.isSpawnAllowed("bskyblock_world", "bskyblock_world:island_1"));
        service.setZoneOverride("bskyblock_world:island_1", true);
        assertTrue(service.isSpawnAllowed("bskyblock_world", "bskyblock_world:island_1"));

        assertTrue(service.isSpawnAllowed("world", "world:wg_home"));
        service.setZoneOverride("world:wg_home", false);
        assertFalse(service.isSpawnAllowed("world", "world:wg_home"));
    }

    @Test
    void slimefunLootBlocksOpItemsAndExcludedWorlds() {
        DrakesSlimefunLootListener loot = new DrakesSlimefunLootListener();
        assertTrue(loot.isAllowedItemId("STEEL_INGOT"));
        assertTrue(loot.isAllowedItemId("ELECTRIC_ORE_GRINDER"));
        assertFalse(loot.isAllowedItemId("VENTUS_GENERATOR"));
        assertFalse(loot.isAllowedItemId("SOLAR_GENERATOR_4"));
        assertFalse(loot.isAllowedItemId("INFINITY_INGOT"));
        assertFalse(loot.isAllowedWorld("clasico"));
        assertFalse(loot.isAllowedWorld("towny_world"));
        assertTrue(loot.isAllowedWorld("world"));
        assertTrue(loot.isAllowedWorld("bskyblock_world"));
    }

    @Test
    void liveDallasWorldNamesGetTheRightMode() {
        DrakesModalityFilter.resetDefaults();
        for (String world : new String[]{"bskyblock_world", "oneblock_world", "onechunk_world_nether", "towny_world"}) {
            assertEquals(DrakesModalityFilter.WorldMode.OPT_IN_ONLY, DrakesModalityFilter.modeOf(world), world);
            assertTrue(DrakesModalityFilter.isSpawnCapable(world), world);
        }
        for (String world : new String[]{"clasico_the_end", "spawnwarps", "mvgam_casino", "feria", "salondejuegos"}) {
            assertFalse(DrakesModalityFilter.isSpawnCapable(world), world);
        }
    }
}
