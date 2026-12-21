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
        assertTrue(DrakesModalityFilter.isWorldAllowed("world"));
        assertTrue(DrakesModalityFilter.isWorldAllowed("world_nether"));
        assertTrue(DrakesModalityFilter.isWorldAllowed("world_the_end"));
        assertTrue(DrakesModalityFilter.isWorldAllowed("boss_arena_1"));
        assertTrue(DrakesModalityFilter.isWorldAllowed("drakes_bosses"));
        assertTrue(DrakesModalityFilter.isWorldAllowed("em_the_sewers"));
    }

    @Test
    void blocksIsolatedModalities() {
        assertFalse(DrakesModalityFilter.isWorldAllowed("clasico"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("clasico_nether"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("towny_world"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("towny_world_nether"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("towny_dev"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("spawnwarps"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("lobby"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("bskyblock_world"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("aoneblock_world"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("onechunk"));
        assertFalse(DrakesModalityFilter.isWorldAllowed("apuestas"));
    }

    @Test
    void disablesItemPowersInBlockedWorldsByDefault() {
        assertTrue(DrakesModalityFilter.disableItemPowersInBlockedWorlds());
    }
}
