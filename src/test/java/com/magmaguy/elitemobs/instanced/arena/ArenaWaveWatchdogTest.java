package com.magmaguy.elitemobs.instanced.arena;

import com.magmaguy.elitemobs.MetadataHandler;
import com.magmaguy.elitemobs.config.ArenasConfig;
import com.magmaguy.elitemobs.config.customarenas.CustomArenasConfigFields;
import com.magmaguy.elitemobs.instanced.MatchInstance;
import com.magmaguy.elitemobs.items.customloottable.CustomLootTable;
import com.magmaguy.elitemobs.mobconstructor.custombosses.CustomBossEntity;
import com.magmaguy.elitemobs.playerdata.database.PlayerData;
import com.magmaguy.magmacore.MagmaCore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ArenaWaveWatchdogTest {
    private ServerMock server;
    private WorldMock world;
    private WorldMock otherWorld;
    private JavaPlugin previousPlugin;
    private PlayerMock player;

    @BeforeEach
    void setUp() throws Exception {
        resetMagmaCore();
        server = MockBukkit.mock();
        world = server.addSimpleWorld("em_adventurers_guild");
        otherWorld = server.addSimpleWorld("other_world");
        previousPlugin = MetadataHandler.PLUGIN;
        MetadataHandler.PLUGIN = MockBukkit.loadWith(PluginMock.class, new ByteArrayInputStream("""
                name: ArenaWatchdogTest
                version: 1
                main: org.mockbukkit.mockbukkit.plugin.PluginMock
                authors: [Autotester]
                """.getBytes(StandardCharsets.UTF_8)));
        MagmaCore.createInstance(MetadataHandler.PLUGIN);
        new ArenasConfig();
        player = server.addPlayer("Tester");
        player.teleport(new Location(world, 219, 10, 295));
        PlayerData.initializeDatabaseConnection();
        waitForPlayerData();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            ArenaInstance.shutdown();
            MatchInstance.shutdown();
        } finally {
            try {
                PlayerData.closeConnection();
                server.getScheduler().waitAsyncTasksFinished();
            } finally {
                MockBukkit.unmock();
                MetadataHandler.PLUGIN = previousPlugin;
                resetMagmaCore();
            }
        }
    }

    private void waitForPlayerData() throws InterruptedException {
        var scheduler = server.getScheduler();
        scheduler.performOneTick();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (Bukkit.getOnlinePlayers().stream().anyMatch(p -> !PlayerData.isDataLoaded(p.getUniqueId()))
                && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        scheduler.performOneTick();
    }

    private static void resetMagmaCore() throws Exception {
        Field instanceField = MagmaCore.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    private CustomArenasConfigFields arenaFields(String filename, int waveCount, boolean cylindrical) {
        CustomArenasConfigFields fields = new CustomArenasConfigFields(filename, true);
        fields.setArenaName("Christmas Arena Test");
        fields.setWaveCount(waveCount);
        fields.setDelayBetweenWaves(5);
        fields.setMinimumPlayerCount(1);
        fields.setMaximumPlayerCount(10);
        fields.setCylindricalArena(cylindrical);
        fields.setSpawnPoints(List.of("name=spawn1:location=em_adventurers_guild,219,10,295"));
        fields.setBossList(List.of(
                "wave=1:spawnPoint=spawn1:boss=test_boss.yml",
                "wave=2:spawnPoint=spawn1:boss=test_boss.yml",
                "wave=3:spawnPoint=spawn1:boss=test_boss.yml"
        ).subList(0, waveCount));
        fields.setArenaRewards(new CustomLootTable(fields));
        return fields;
    }

    private ArenaContainer boxContainer(CustomArenasConfigFields fields) {
        return new ArenaContainer(
                fields,
                new Location(world, 257, 6, 333),
                new Location(world, 181, 91, 257),
                new Location(world, 219, 10, 295),
                new Location(world, 219, 10, 350));
    }

    private ArenaInstance createActiveArena(int waveCount) {
        CustomArenasConfigFields fields = arenaFields("christmas_test.yml", waveCount, false);
        ArenaContainer container = boxContainer(fields);
        ArenaInstance arena = new ArenaInstance(fields, container);
        arena.getPlayers().add(player);
        arena.setArenaActiveForTest(1);
        return arena;
    }

    private CustomBossEntity mockBoss(Location initialLocation, boolean valid, boolean chunkLoaded) {
        CustomBossEntity boss = mock(CustomBossEntity.class);
        LivingEntity living = mock(LivingEntity.class);
        Location[] currentLoc = {initialLocation.clone()};
        when(boss.exists()).thenReturn(true);
        when(boss.getLivingEntity()).thenReturn(living);
        when(boss.getLocation()).thenAnswer(inv -> currentLoc[0]);
        when(boss.getSpawnLocation()).thenReturn(new Location(world, 219, 10, 295));
        when(boss.getName()).thenReturn("Ice Golem Bouncer");

        when(living.isDead()).thenReturn(false);
        when(living.isValid()).thenReturn(valid);
        when(living.getHealth()).thenReturn(100.0);
        when(living.getLocation()).thenAnswer(inv -> currentLoc[0]);
        when(living.teleport(any(Location.class))).thenAnswer(inv -> {
            Location target = inv.getArgument(0);
            currentLoc[0] = target.clone();
            return true;
        });

        if (chunkLoaded && initialLocation.getWorld() != null) {
            initialLocation.getWorld().getChunkAt(initialLocation).load();
        }
        return boss;
    }

    @Test
    void containerMarginAllowsSmallWallOverlapButCatchesEscapedMobs() {
        CustomArenasConfigFields boxFields = arenaFields("box.yml", 1, false);
        ArenaContainer box = boxContainer(boxFields);

        assertTrue(box.contains(new Location(world, 257, 10, 295), 1.5, 1.0));
        assertTrue(box.contains(new Location(world, 258.0, 10, 295), 1.5, 1.0));
        assertFalse(box.contains(new Location(world, 259.0, 10, 295), 1.5, 1.0));
        assertTrue(box.contains(new Location(world, 219, 5.5, 295), 1.5, 1.0));
        assertFalse(box.contains(new Location(world, 219, 4.5, 295), 1.5, 1.0));
        assertFalse(box.contains(new Location(world, 219, 92.5, 295), 1.5, 1.0));
        assertFalse(box.contains(new Location(otherWorld, 219, 10, 295), 1.5, 1.0));

        CustomArenasConfigFields cylFields = arenaFields("cyl.yml", 1, true);
        ArenaContainer cyl = new ArenaContainer(
                cylFields,
                new Location(world, -10, 10, -10),
                new Location(world, 10, 30, 10),
                new Location(world, 0, 12, 0),
                new Location(world, 0, 12, 20));
        assertTrue(cyl.contains(new Location(world, 11.0, 15, 0), 1.5, 1.0));
        assertFalse(cyl.contains(new Location(world, 12.0, 15, 0), 1.5, 1.0));
    }

    @Test
    void outOfBoundsMobIsTeleportedBackToWaveSpawnPoint() {
        ArenaInstance arena = createActiveArena(3);
        Location spawnPoint = new Location(world, 219, 10, 295);
        world.getChunkAt(spawnPoint).load();
        Location escaped = new Location(world, 265, 20, 300);
        CustomBossEntity boss = mockBoss(escaped, true, true);

        arena.registerTrackedMobForTest(boss, spawnPoint, 1_000L);
        arena.tickWatchdog(2_000L);

        assertEquals(1, arena.getCurrentWave());
        assertTrue(arena.getCustomBosses().contains(boss));
        assertTrue(arena.getContainer().contains(boss.getLocation()));
        verify(boss, never()).remove(any());
    }

    @Test
    void outOfBoundsMobWithFailedTeleportIsRemovedAndAdvancesWave() {
        ArenaInstance arena = createActiveArena(3);
        Location spawnPoint = new Location(world, 219, 10, 295);
        world.getChunkAt(spawnPoint).load();
        Location escaped = new Location(world, 265, 20, 300);
        CustomBossEntity boss = mockBoss(escaped, true, true);
        when(boss.getLivingEntity().teleport(any(Location.class))).thenReturn(false);

        arena.registerTrackedMobForTest(boss, spawnPoint, 1_000L);
        arena.tickWatchdog(2_000L);

        assertFalse(arena.getCustomBosses().contains(boss));
        assertEquals(2, arena.getCurrentWave(), "wave must advance when out-of-bounds mob cannot return");
        verify(boss).remove(any());
    }

    @Test
    void stuckMobTeleportsNearPlayerThenRemovesAfterLongerTimeout() {
        ArenaInstance arena = createActiveArena(3);
        arena.setStuckTimeoutsForTest(10_000L, 25_000L);
        Location spawnPoint = new Location(world, 219, 10, 295);
        world.getChunkAt(spawnPoint).load();
        player.teleport(new Location(world, 200, 10, 270));
        world.getChunkAt(player.getLocation()).load();

        // Mob is >16 blocks away from player, inside the arena
        Location stuckSpot = new Location(world, 240, 10, 315);
        CustomBossEntity boss = mockBoss(stuckSpot, true, true);
        arena.registerTrackedMobForTest(boss, spawnPoint, 1_000L);

        // Before teleport timeout: untouched
        arena.tickWatchdog(9_000L);
        assertEquals(stuckSpot, boss.getLocation());
        assertEquals(1, arena.getCurrentWave());

        // At teleport timeout: teleported near player
        arena.tickWatchdog(11_000L);
        assertEquals(player.getLocation(), boss.getLocation());
        assertTrue(arena.getCustomBosses().contains(boss));
        assertEquals(1, arena.getCurrentWave());

        // Player moves away again without fighting; after remove timeout, mob is removed and wave advances
        player.teleport(new Location(world, 250, 10, 325));
        arena.tickWatchdog(27_000L);
        assertFalse(arena.getCustomBosses().contains(boss));
        assertEquals(2, arena.getCurrentWave());
    }

    @Test
    void mobBeingFoughtByPlayerIsNeverRemoved() {
        ArenaInstance arena = createActiveArena(3);
        arena.setStuckTimeoutsForTest(5_000L, 10_000L);
        Location spawnPoint = new Location(world, 219, 10, 295);
        world.getChunkAt(spawnPoint).load();
        player.teleport(new Location(world, 222, 10, 295));
        world.getChunkAt(player.getLocation()).load();

        CustomBossEntity boss = mockBoss(spawnPoint, true, true);
        arena.registerTrackedMobForTest(boss, spawnPoint, 1_000L);

        arena.tickWatchdog(50_000L);
        arena.recordMobDamage(boss, 50_000L);
        arena.tickWatchdog(55_000L);

        assertTrue(arena.getCustomBosses().contains(boss));
        assertEquals(1, arena.getCurrentWave());
        verify(boss, never()).remove(any());
    }

    @Test
    void invalidMobsAreRemovedWithoutDoubleWaveAdvance() {
        ArenaInstance arena = createActiveArena(3);
        Location spawnPoint = new Location(world, 219, 10, 295);
        world.getChunkAt(spawnPoint).load();

        CustomBossEntity invalidBoss = mockBoss(spawnPoint, false, true);
        LivingEntity nonElite = (LivingEntity) world.spawnEntity(spawnPoint, EntityType.ZOMBIE);
        nonElite.remove();

        arena.registerTrackedMobForTest(invalidBoss, spawnPoint, 1_000L);
        arena.registerTrackedEntityForTest(nonElite, spawnPoint, 1_000L);

        arena.tickWatchdog(2_000L);

        assertTrue(arena.getCustomBosses().isEmpty());
        assertEquals(2, arena.getCurrentWave(), "removing multiple invalid mobs must advance exactly one wave");
    }

    @Test
    void watchdogDoesNothingWhileIdleOrBetweenWaves() {
        ArenaInstance arena = createActiveArena(3);
        Location spawnPoint = new Location(world, 219, 10, 295);
        Location escaped = new Location(world, 265, 20, 300);
        CustomBossEntity boss = mockBoss(escaped, true, true);
        arena.registerTrackedMobForTest(boss, spawnPoint, 1_000L);

        arena.setArenaCooldownForTest(1);
        arena.tickWatchdog(2_000L);
        assertEquals(escaped, boss.getLocation());
        assertEquals(1, arena.getCurrentWave());

        arena.destroyMatch();
        arena.tickWatchdog(3_000L);
        assertEquals(0, arena.getCurrentWave());
    }
}
