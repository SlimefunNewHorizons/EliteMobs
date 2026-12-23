package com.magmaguy.elitemobs.combatsystem;

import com.magmaguy.elitemobs.MetadataHandler;
import com.magmaguy.elitemobs.advancedcombat.CombatTestEntities;
import com.magmaguy.elitemobs.api.EliteMobDamagedByPlayerEventFilter;
import com.magmaguy.elitemobs.api.internal.RemovalReason;
import com.magmaguy.elitemobs.mobconstructor.EliteEntity;
import org.bukkit.Bukkit;
import org.bukkit.entity.Arrow;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Vanilla experience needs a player on record as the killer, whatever kind of hit was the last one. */
class KillCreditTest {
    private JavaPlugin previousPlugin;
    private PlayerMock player;
    private EliteEntity target;

    @BeforeEach
    void open() {
        var server = MockBukkit.mock();
        previousPlugin = MetadataHandler.PLUGIN;
        MetadataHandler.PLUGIN = MockBukkit.createMockPlugin();
        player = server.addPlayer();
        target = CombatTestEntities.spawnElite(player.getLocation().add(0, 0, 6));
    }

    @AfterEach
    void close() {
        try {
            target.remove(RemovalReason.SHUTDOWN);
        } finally {
            MockBukkit.unmock();
            MetadataHandler.PLUGIN = previousPlugin;
        }
    }

    @Test
    void aLethalProjectileOnAModeledEliteCreditsTheShooter() {
        Bukkit.getPluginManager().registerEvents(new EliteMobDamagedByPlayerEventFilter(), MetadataHandler.PLUGIN);
        var body = target.getLivingEntity();
        Arrow arrow = player.getWorld().spawn(player.getLocation(), Arrow.class);
        arrow.setShooter(player);
        assertNull(body.getKiller());

        CombatDamageContext.runPlayerToEliteBypass(() ->
                EliteMobDamagedByPlayerEventFilter.applyModeledProjectileHit(player, target, arrow, 10_000D));

        assertTrue(body.isDead());
        assertEquals(player, body.getKiller());
    }

    @Test
    void missingPlayerOrTargetIsIgnored() {
        KillCredit.credit(null, player);
        KillCredit.credit(target.getLivingEntity(), null);
        assertNull(target.getLivingEntity().getKiller());
    }
}
