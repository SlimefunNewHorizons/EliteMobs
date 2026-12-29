package com.magmaguy.elitemobs.instanced.arena;

import com.magmaguy.elitemobs.MetadataHandler;
import com.magmaguy.elitemobs.api.EliteExplosionEvent;
import com.magmaguy.elitemobs.config.ArenasConfig;
import com.magmaguy.elitemobs.config.customarenas.CustomArenasConfigFields;
import com.magmaguy.elitemobs.config.powers.PowersConfigFields;
import com.magmaguy.elitemobs.instanced.MatchInstance;
import com.magmaguy.elitemobs.items.customloottable.CustomLootTable;
import com.magmaguy.elitemobs.playerdata.database.PlayerData;
import com.magmaguy.magmacore.MagmaCore;
import com.magmaguy.magmacore.util.TemporaryBlockManager;
import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ArenaBlockProtectionTest {
    private ServerMock server;
    private WorldMock world;
    private JavaPlugin previousPlugin;
    private PlayerMock player;
    private ArenaInstance.ArenaInstanceEvents listener;

    @BeforeEach
    void setUp() throws Exception {
        resetMagmaCore();
        server = MockBukkit.mock();
        world = server.addSimpleWorld("em_adventurers_guild");
        previousPlugin = MetadataHandler.PLUGIN;
        MetadataHandler.PLUGIN = MockBukkit.loadWith(PluginMock.class, new ByteArrayInputStream("""
                name: ArenaBlockProtectionTest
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
        listener = new ArenaInstance.ArenaInstanceEvents();
        server.getPluginManager().registerEvents(listener, MetadataHandler.PLUGIN);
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

    private ArenaInstance createArena(boolean active) {
        CustomArenasConfigFields fields = new CustomArenasConfigFields("christmas_arena_test.yml", true);
        fields.setArenaName("Christmas Arena Test");
        fields.setWaveCount(1);
        fields.setDelayBetweenWaves(5);
        fields.setMinimumPlayerCount(1);
        fields.setMaximumPlayerCount(10);
        fields.setCylindricalArena(false);
        fields.setSpawnPoints(List.of("name=spawn1:location=em_adventurers_guild,219,10,295"));
        fields.setBossList(List.of("wave=1:spawnPoint=spawn1:boss=test_boss.yml"));
        fields.setArenaRewards(new CustomLootTable(fields));
        ArenaContainer container = new ArenaContainer(
                fields,
                new Location(world, 257, 6, 333),
                new Location(world, 181, 91, 257),
                new Location(world, 219, 10, 295),
                new Location(world, 219, 10, 350));
        ArenaInstance arena = new ArenaInstance(fields, container);
        if (active) {
            arena.getPlayers().add(player);
            arena.setArenaActiveForTest(1);
        }
        return arena;
    }

    @Test
    void entityChangeBlockIsCancelledInsideActiveArenaOnly() {
        ArenaInstance arena = createArena(false);
        Location insideLoc = new Location(world, 219, 10, 295);
        Location outsideLoc = new Location(world, 300, 10, 300);
        Block insideBlock = world.getBlockAt(insideLoc);
        Block outsideBlock = world.getBlockAt(outsideLoc);
        insideBlock.setType(Material.SANDSTONE);
        outsideBlock.setType(Material.SANDSTONE);

        Enderman enderman = world.spawn(insideLoc, Enderman.class);

        // Idle arena: not cancelled.
        EntityChangeBlockEvent idleEvent = new EntityChangeBlockEvent(enderman, insideBlock, Material.AIR.createBlockData());
        listener.onEntityChangeBlock(idleEvent);
        assertFalse(idleEvent.isCancelled());

        // Active arena: mob change inside is cancelled, outside is allowed, player is allowed.
        arena.getPlayers().add(player);
        arena.setArenaActiveForTest(1);

        EntityChangeBlockEvent insideEvent = new EntityChangeBlockEvent(enderman, insideBlock, Material.AIR.createBlockData());
        listener.onEntityChangeBlock(insideEvent);
        assertTrue(insideEvent.isCancelled());

        EntityChangeBlockEvent outsideEvent = new EntityChangeBlockEvent(enderman, outsideBlock, Material.AIR.createBlockData());
        listener.onEntityChangeBlock(outsideEvent);
        assertFalse(outsideEvent.isCancelled());

        EntityChangeBlockEvent playerEvent = new EntityChangeBlockEvent(player, insideBlock, Material.AIR.createBlockData());
        listener.onEntityChangeBlock(playerEvent);
        assertFalse(playerEvent.isCancelled());
    }

    @Test
    void explosionsStripOnlyActiveArenaBlocks() {
        createArena(true);
        Block insideBlock = world.getBlockAt(219, 10, 295);
        Block outsideBlock = world.getBlockAt(300, 10, 300);
        insideBlock.setType(Material.STONE);
        outsideBlock.setType(Material.STONE);

        Creeper creeper = world.spawn(insideBlock.getLocation(), Creeper.class);
        List<Block> entityBlocks = new ArrayList<>(List.of(insideBlock, outsideBlock));
        EntityExplodeEvent entityExplode = new EntityExplodeEvent(creeper, insideBlock.getLocation(), entityBlocks, 3.0f, ExplosionResult.DESTROY);
        listener.onEntityExplode(entityExplode);
        assertFalse(entityExplode.isCancelled());
        assertEquals(List.of(outsideBlock), entityBlocks);

        List<Block> blockExplodeList = new ArrayList<>(List.of(insideBlock, outsideBlock));
        BlockExplodeEvent blockExplode = new BlockExplodeEvent(insideBlock, insideBlock.getState(), blockExplodeList, 3.0f, ExplosionResult.DESTROY);
        listener.onBlockExplode(blockExplode);
        assertEquals(List.of(outsideBlock), blockExplodeList);

        List<BlockState> eliteStates = new ArrayList<>(List.of(insideBlock.getState()));
        EliteExplosionEvent eliteExplosion = new EliteExplosionEvent(null, mock(PowersConfigFields.class), insideBlock.getLocation(), eliteStates);
        listener.onEliteExplosion(eliteExplosion);
        assertTrue(eliteExplosion.isCancelled());
        assertTrue(eliteStates.isEmpty());
    }

    @Test
    void temporaryBlocksAreRestoredWhenArenaEnds() {
        ArenaInstance arena = createArena(true);
        Location insideLoc = new Location(world, 220, 12, 296);
        world.getChunkAt(insideLoc).load();
        Block block = world.getBlockAt(insideLoc);
        block.setType(Material.SANDSTONE);

        assertTrue(ArenaInstance.isActiveArenaLocation(insideLoc));
        ArenaInstance.trackTemporaryBlock(block);
        TemporaryBlockManager.addTemporaryBlock(block, 2400, Material.BONE_BLOCK, false);
        assertEquals(Material.BONE_BLOCK, block.getType());

        arena.destroyMatch();

        assertEquals(Material.SANDSTONE, block.getType());
        assertFalse(ArenaInstance.isActiveArenaLocation(insideLoc));
    }
}
