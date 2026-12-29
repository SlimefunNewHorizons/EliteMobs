package com.magmaguy.elitemobs.instanced.arena;

import com.magmaguy.elitemobs.MetadataHandler;
import com.magmaguy.elitemobs.api.ArenaCompleteEvent;
import com.magmaguy.elitemobs.api.ArenaStartEvent;
import com.magmaguy.elitemobs.api.EliteExplosionEvent;
import com.magmaguy.elitemobs.api.EliteMobDamagedByPlayerEvent;
import com.magmaguy.elitemobs.api.EliteMobDeathEvent;
import com.magmaguy.elitemobs.api.internal.RemovalReason;
import com.magmaguy.elitemobs.config.AdventurersGuildConfig;
import com.magmaguy.elitemobs.config.ArenasConfig;
import com.magmaguy.elitemobs.config.ItemSettingsConfig;
import com.magmaguy.elitemobs.config.customarenas.CustomArenasConfigFields;
import com.magmaguy.elitemobs.entitytracker.EntityTracker;
import com.magmaguy.elitemobs.instanced.MatchInstance;
import com.magmaguy.elitemobs.mobconstructor.EliteEntity;
import com.magmaguy.elitemobs.mobconstructor.custombosses.CustomBossEntity;
import com.magmaguy.elitemobs.playerdata.ElitePlayerInventory;
import com.magmaguy.elitemobs.playerdata.database.PlayerData;
import com.magmaguy.elitemobs.thirdparty.mythicmobs.MythicMobsInterface;
import com.magmaguy.elitemobs.utils.ConfigurationLocation;
import com.magmaguy.elitemobs.utils.EventCaller;

import com.magmaguy.magmacore.util.ChatColorConverter;
import com.magmaguy.magmacore.util.Logger;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;


import java.util.*;
import java.util.concurrent.ConcurrentHashMap;


public class ArenaInstance extends MatchInstance {

    @Getter
    private static final HashMap<String, ArenaInstance> arenaInstances = new HashMap<>();
    private static final Map<String, ArenaContainer> containers = new HashMap<>();
    // Keyed by the filename of the arena whose lock is shared: see lockDefinition.
    private static final Map<String, ArenaLock> locks = new HashMap<>();

    // Arenas whose configured worlds aren't loaded yet. On every WorldLoadEvent we
    // try to drain matches whose corner1 world name equals the freshly-loaded
    // world's name. Keyed by world name (lower-case) for deterministic lookup
    // even when worlds are registered under odd-cased filenames. Multimap shape
    // because multiple arenas can live in the same world.
    private static final Map<String, List<CustomArenasConfigFields>> pendingArenas = new ConcurrentHashMap<>();

    // Small margins prevent jitter-teleporting mobs knocked onto an arena wall while still catching escapes.
    static final double CONTAINMENT_HORIZONTAL_MARGIN = 1.5;
    static final double CONTAINMENT_VERTICAL_MARGIN = 1.0;
    // A player within this distance is considered actively engaging or able to reach the mob.
    static final double PLAYER_COMBAT_DISTANCE = 16.0;
    // Timeouts before rescuing an unengaged/unreachable mob and, if still unengaged, removing it to unblock the wave.
    static final long STUCK_TELEPORT_TIMEOUT_MS = 25_000L;
    static final long STUCK_REMOVE_TIMEOUT_MS = 60_000L;

    public static void shutdown() {
        for (ArenaInstance instance : new ArrayList<>(arenaInstances.values())) {
            instance.cancelArenaTasks();
            instance.restoreTemporaryBlocks();
        }
        arenaInstances.clear();
        pendingArenas.clear();
        containers.clear();
        locks.clear();
    }

    /** Returns the active arena containing {@code location}, or {@code null} if none. */
    public static ArenaInstance findActiveArenaAt(Location location) {
        if (location == null || location.getWorld() == null) return null;
        for (ArenaInstance arenaInstance : arenaInstances.values()) {
            if (arenaInstance.isBlockProtectionActive() && arenaInstance.isInRegion(location)) {
                return arenaInstance;
            }
        }
        return null;
    }

    /** Returns whether {@code location} lies inside an active arena. */
    public static boolean isActiveArenaLocation(Location location) {
        return findActiveArenaAt(location) != null;
    }

    /** Records the original block state before a temporary block is placed inside an active arena. */
    public static void trackTemporaryBlock(Block block) {
        if (block == null) return;
        ArenaInstance arenaInstance = findActiveArenaAt(block.getLocation());
        if (arenaInstance == null) return;
        arenaInstance.originalTemporaryBlocks.putIfAbsent(BlockCoord.of(block), block.getBlockData().clone());
    }

    @Getter
    private final HashSet<CustomBossEntity> customBosses = new HashSet<>();
    private final HashSet<Entity> nonEliteMobsEntities = new HashSet<>();
    private final Map<Object, MobWatchState> mobWatchStates = new IdentityHashMap<>();
    private final Map<BlockCoord, BlockData> originalTemporaryBlocks = new LinkedHashMap<>();
    private final HashMap<Integer, String> waveMessage = new HashMap<>();
    @Getter
    private final HashMap<Player, Double> roundDamage = new HashMap<>();

    private long stuckTeleportTimeoutMs = STUCK_TELEPORT_TIMEOUT_MS;
    private long stuckRemoveTimeoutMs = STUCK_REMOVE_TIMEOUT_MS;
    private BukkitTask watchdogTask;
    private int waveSpawnTaskId = -1;
    private int endMatchTaskId = -1;

    @Getter
    private CustomArenasConfigFields customArenasConfigFields;
    @Getter
    private ArenaWaves arenaWaves;
    @Getter
    private final ArenaContainer container;
    @Getter
    private int currentWave = 0;
    @Getter
    private ArenaState arenaState = ArenaState.IDLE;

    private int highestArenaMobLevel = -1;

    public ArenaInstance(CustomArenasConfigFields customArenasConfigFields, Location corner1, Location corner2, Location startLocation, Location exitLocation) {
        this(customArenasConfigFields, new ArenaContainer(customArenasConfigFields, corner1, corner2, startLocation, exitLocation));
    }

    public ArenaInstance(CustomArenasConfigFields customArenasConfigFields, ArenaContainer container) {
        this(customArenasConfigFields, container, prepareWaves(customArenasConfigFields, container));
    }

    private static ArenaWaves prepareWaves(CustomArenasConfigFields fields, ArenaContainer container) {
        ArenaWaves waves = new ArenaWaves(fields.getBossList());
        waves.validate(fields.getWaveCount(), container);
        return waves;
    }

    private ArenaInstance(CustomArenasConfigFields customArenasConfigFields, ArenaContainer container, ArenaWaves waves) {
        super(container.start(), container.exit(), customArenasConfigFields.getMinimumPlayerCount(), customArenasConfigFields.getMaximumPlayerCount());
        this.container = container;
        if (cancelled) return;
        super.lobbyLocation = container.lobby();
        this.world = container.start().getWorld();
        this.state = InstancedRegionState.WAITING;

        this.customArenasConfigFields = customArenasConfigFields;
        this.arenaWaves = waves;


        arenaInstances.put(customArenasConfigFields.getFilename(), this);
        for (String string : customArenasConfigFields.getArenaMessages()) {
            String message = "";
            int wave = 0;
            int start = 0;
            while (start < string.length()) {
                int end = string.indexOf(':', start);
                String subString = end < 0 ? string.substring(start) : string.substring(start, end);
                String[] finalString = subString.split("=", 2);
                if (finalString.length < 2) {
                    Logger.warn("Failed to parse arena message entry " + subString + " for arena " + customArenasConfigFields.getFilename());
                } else {
                    String key = ChatColor.stripColor(finalString[0]).toLowerCase(Locale.ROOT);
                    switch (key) {
                        case "wave":
                            try {
                                wave = Integer.parseInt(finalString[1]);
                            } catch (Exception ex) {
                                Logger.warn("Failed to parse wave for entry " + subString + " for arena " + customArenasConfigFields.getFilename());
                            }
                            break;
                        case "message":
                            // Message text may contain colons (translations often add one); it runs until a following
                            // wave field or the end of the entry.
                            int textStart = start + subString.indexOf('=') + 1;
                            int nextWave = string.toLowerCase(Locale.ROOT).indexOf(":wave=", textStart);
                            end = nextWave;
                            message = nextWave < 0 ? string.substring(textStart) : string.substring(textStart, nextWave);
                            break;
                        default:
                            Logger.warn("Failed to parse arena message entry " + subString + " for arena " + customArenasConfigFields.getFilename());
                    }
                }
                if (end < 0) break;
                start = end + 1;
            }
            if (!message.isEmpty() && wave > 0) waveMessage.put(wave, ChatColorConverter.convert(message));
        }

        super.permission = customArenasConfigFields.getPermission();
    }

    public static void initializeArena(CustomArenasConfigFields customArenasConfigFields) {
        if (!Bukkit.isPrimaryThread()) {
            // MatchInstance's constructor fires the synchronous MatchInstantiateEvent,
            // which Bukkit refuses off the main thread, and pendingArenas is otherwise
            // only touched on the main thread. Async initialization — e.g. the reload
            // right after a DLC install when the arena's world is already loaded —
            // must hop before constructing anything.
            Bukkit.getScheduler().runTask(MetadataHandler.PLUGIN,
                    () -> initializeArena(customArenasConfigFields));
            return;
        }
        if (arenaInstances.containsKey(customArenasConfigFields.getFilename())) return;
        CustomArenasConfigFields geometry;
        CustomArenasConfigFields lockOwner;
        try {
            geometry = geometryDefinition(customArenasConfigFields);
            lockOwner = lockDefinition(customArenasConfigFields);
        } catch (IllegalArgumentException failure) {
            Logger.warn(failure.getMessage());
            return;
        }
        Location corner1 = ConfigurationLocation.serialize(geometry.getCorner1());
        Location corner2 = ConfigurationLocation.serialize(geometry.getCorner2());
        Location startLocation = ConfigurationLocation.serialize(geometry.getStartLocation());
        Location exitLocation = ConfigurationLocation.serialize(geometry.getExitLocation());
        if (corner1 == null || corner2 == null || startLocation == null || exitLocation == null) {
            //Logger.warn("Failed to correctly initialize arena " + customArenasConfigFields.getFilename() + " due to invalid locations for corner1/corner2/startLocation/exitLocation");
            return;
        }
        if (corner1.getWorld() == null || corner2.getWorld() == null || startLocation.getWorld() == null || exitLocation.getWorld() == null) {
            // World not loaded yet (typical: EliteMobs enables before Multiverse / before
            // server-startup world load finishes). Park the config in pendingArenas keyed by
            // the corner1 world name; ArenaInstanceEvents.onWorldLoad will retry as worlds
            // come up. Without this, the arena is silently dropped and NPCs reporting it as
            // their target fail with "Invalid arena name!" until /em reload is run.
            String worldName = extractWorldName(geometry.getCorner1());
            if (worldName != null) {
                pendingArenas.computeIfAbsent(worldName.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(customArenasConfigFields);
            }
            return;
        }
        try {
            ArenaLock lock = locks.computeIfAbsent(lockOwner.getFilename(), ignored -> new ArenaLock());
            ArenaContainer container = containers.computeIfAbsent(geometry.getFilename(), ignored ->
                    new ArenaContainer(geometry, corner1, corner2, startLocation, exitLocation, lock));
            new ArenaInstance(customArenasConfigFields, container);
        } catch (IllegalArgumentException failure) {
            Logger.warn("Cannot initialize arena " + customArenasConfigFields.getFilename() + ": " + failure.getMessage());
        }
    }

    static CustomArenasConfigFields geometryDefinition(CustomArenasConfigFields definition) {
        java.util.Set<String> visited = new HashSet<>();
        while (true) {
            if (!visited.add(definition.getFilename()))
                throw new IllegalArgumentException("Cyclic arenaContainer reference: " + visited);
            String reference = definition.getArenaContainer();
            if (reference == null || reference.isBlank()) return definition;
            var parent = com.magmaguy.elitemobs.config.customarenas.CustomArenasConfig.getCustomArena(reference);
            if (parent == null)
                throw new IllegalArgumentException("Unknown arenaContainer '" + reference + "' in " + definition.getFilename());
            definition = parent;
        }
    }

    /**
     * The arena whose lock this arena's runs share. An arena with its own bounds may join another
     * arena's lock with {@code lockContainer}, keeping its own region: neither can start while the
     * other runs. Runs that share a container through {@code arenaContainer} always share that
     * container's lock, so {@code lockContainer} is read from the geometry owner only. References
     * may chain; unknown references and cycles are rejected, as for {@code arenaContainer}.
     */
    static CustomArenasConfigFields lockDefinition(CustomArenasConfigFields definition) {
        String ignored = definition.getArenaContainer() == null || definition.getArenaContainer().isBlank()
                ? null : definition.getLockContainer();
        if (ignored != null && !ignored.isBlank())
            Logger.warn("Arena " + definition.getFilename() + " sets both arenaContainer and lockContainer;"
                    + " lockContainer is ignored because it already shares its container's lock.");
        java.util.Set<String> visited = new LinkedHashSet<>();
        while (true) {
            CustomArenasConfigFields geometry = geometryDefinition(definition);
            if (!visited.add(geometry.getFilename()))
                throw new IllegalArgumentException("Cyclic lockContainer reference: " + visited);
            String reference = geometry.getLockContainer();
            if (reference == null || reference.isBlank()) return geometry;
            var parent = com.magmaguy.elitemobs.config.customarenas.CustomArenasConfig.getCustomArena(reference);
            if (parent == null)
                throw new IllegalArgumentException("Unknown lockContainer '" + reference + "' in " + geometry.getFilename());
            definition = parent;
        }
    }

    /**
     * Pulls the world-name token out of a ConfigurationLocation string of shape
     * {@code worldName,x,y,z[,yaw,pitch]}. Used to route pending arenas to the
     * right bucket without materialising a Location (whose world is null at
     * this point anyway).
     */
    private static String extractWorldName(String configurationLocationString) {
        if (configurationLocationString == null) return null;
        int comma = configurationLocationString.indexOf(',');
        if (comma <= 0) return null;
        return configurationLocationString.substring(0, comma).trim();
    }

    @Override
    protected boolean isInRegion(Location location) {
        return container.contains(location);
    }

    @Override
    public boolean isAcceptingNewPlayers() {
        return !resetting && super.isAcceptingNewPlayers() && container.availableTo(this);
    }

    @Override
    protected boolean reserveAdmission() { return container.acquire(this); }

    @Override
    protected void abortAdmission() {
        if (players.isEmpty() && spectators.isEmpty()) container.release(this);
    }

    @Override
    protected boolean isAcceptingSpectator(Player player, boolean wasPlayer) {
        return !isDefunct() && container.availableTo(this);
    }

    @Override
    public void removeSpectator(Player player) {
        super.removeSpectator(player);
        if (state == InstancedRegionState.WAITING) abortAdmission();
    }

    @Override
    protected void startMatch() {
        super.startMatch();
        // Damage left over from the previous run must not decide this run's reward eligibility.
        roundDamage.clear();
        arenaWatchdog();
        new EventCaller(new ArenaStartEvent(this));
        nextWave();
    }

    private void nextWave() {
        currentWave++;
        arenaState = ArenaState.COOLDOWN;
        if (waveMessage.get(currentWave) != null) {
            players.forEach(player -> player.sendMessage(waveMessage.get(currentWave)));
            spectators.forEach(player -> player.sendMessage(waveMessage.get(currentWave)));
        }

        doRewards();
        if (currentWave > customArenasConfigFields.getWaveCount()) {
            victory();
            return;
        }

        int delayBetweenWaves = customArenasConfigFields.getDelayBetweenWaves();
        if (customArenasConfigFields.getIntermissionWaves().contains(currentWave)) {
            delayBetweenWaves *= 2;
        }

        cancelScheduledTask(waveSpawnTaskId);
        long scheduledRun = runGeneration;
        waveSpawnTaskId = Bukkit.getScheduler().scheduleSyncDelayedTask(MetadataHandler.PLUGIN, () -> {
            waveSpawnTaskId = -1;
            if (scheduledRun != runGeneration || arenaState == ArenaState.IDLE) return;
            String title = ArenasConfig.getWaveTitle();
            String subtitle = ArenasConfig.getWaveSubtitle();
            if (title == null) title = "";
            if (subtitle == null) subtitle = "";

            String finalTitle = title;
            String finalSubtitle = subtitle;
            players.forEach(player -> player.sendTitle(finalTitle.replace("$wave", currentWave + ""), finalSubtitle.replace("$wave", currentWave + ""), 0, 20, 0));
            spectators.forEach(player -> player.sendTitle(finalTitle.replace("$wave", currentWave + ""), finalSubtitle.replace("$wave", currentWave + ""), 0, 20, 0));
            try {
                if (!spawnBosses()) {
                    Logger.warn("Arena " + customArenasConfigFields.getFilename() + " wave " + currentWave
                            + " could not spawn its required mobs. Ending this run without completing the wave.");
                    if (scheduledRun == runGeneration && arenaState != ArenaState.IDLE) defeat();
                    return;
                }
            } catch (RuntimeException failure) {
                Logger.warn("Arena wave admission failed: " + failure.getMessage());
                if (scheduledRun == runGeneration && arenaState != ArenaState.IDLE) defeat();
                return;
            }
            if (scheduledRun != runGeneration || arenaState == ArenaState.IDLE) return;
            arenaState = ArenaState.ACTIVE;
            roundDamage.clear();
        }, 20L * delayBetweenWaves);
    }

    private void arenaWatchdog() {
        if (watchdogTask != null) {
            watchdogTask.cancel();
            watchdogTask = null;
        }
        watchdogTask = new BukkitRunnable() {
            @Override
            public void run() {
                tickWatchdog(System.currentTimeMillis());
            }
        }.runTaskTimer(MetadataHandler.PLUGIN, 0L, 20L);
    }

    void tickWatchdog(long nowMillis) {
        if (arenaState != ArenaState.ACTIVE) return;
        long scheduledRun = runGeneration;
        for (CustomBossEntity customBossEntity : new ArrayList<>(customBosses)) {
            if (scheduledRun != runGeneration || arenaState != ArenaState.ACTIVE) return;
            processTrackedMob(
                    customBossEntity,
                    customBossEntity.getLivingEntity(),
                    customBossEntity.exists(),
                    bossDisplayName(customBossEntity),
                    () -> safeRemoveCustomBoss(customBossEntity),
                    () -> removeBoss(customBossEntity),
                    nowMillis);
        }
        for (Entity entity : new ArrayList<>(nonEliteMobsEntities)) {
            if (scheduledRun != runGeneration || arenaState != ArenaState.ACTIVE) return;
            processTrackedMob(
                    entity,
                    entity,
                    entity.isValid(),
                    entity.getType().name(),
                    () -> safeRemoveEntity(entity),
                    () -> removeBoss(entity),
                    nowMillis);
        }
        if (scheduledRun == runGeneration) advanceWaveIfCleared();
    }

    private void processTrackedMob(Object key,
                                   Entity entity,
                                   boolean exists,
                                   String mobName,
                                   Runnable entityRemover,
                                   Runnable listRemover,
                                   long nowMillis) {
        if (!exists || entity == null || entity.isDead() || !entity.isValid()) {
            entityRemover.run();
            listRemover.run();
            Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave + ": removed invalid/dead mob " + mobName + ".");
            return;
        }

        Location loc = entity.getLocation();
        if (loc == null || loc.getWorld() == null || !isChunkLoaded(loc)) {
            entityRemover.run();
            listRemover.run();
            Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave + ": removed unloaded mob " + mobName + ".");
            return;
        }

        MobWatchState state = mobWatchStates.computeIfAbsent(key, ignored ->
                new MobWatchState(defaultSpawnPoint(key), loc, currentHealth(entity), nowMillis));

        if (!container.contains(loc, CONTAINMENT_HORIZONTAL_MARGIN, CONTAINMENT_VERTICAL_MARGIN)) {
            Location returnTarget = findSafeReturnLocation(state.spawnPoint, loc);
            if (returnTarget != null && teleportMob(entity, returnTarget)) {
                Location updated = entity.getLocation();
                state.lastPosition = updated == null ? returnTarget.clone() : updated.clone();
                Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave
                        + ": returned out-of-bounds mob " + mobName + " to " + formatLocation(returnTarget) + ".");
            } else {
                entityRemover.run();
                listRemover.run();
                Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave
                        + ": removed out-of-bounds mob " + mobName + " (no safe return position).");
            }
            return;
        }

        double health = currentHealth(entity);
        if (health < state.lastHealth) {
            state.lastCombatActivityMillis = nowMillis;
            state.rescueTeleportAttempted = false;
        }
        state.lastHealth = health;

        if (hasNearbyActivePlayer(loc)) {
            state.lastCombatActivityMillis = nowMillis;
            state.rescueTeleportAttempted = false;
            state.lastPosition = loc.clone();
            return;
        }

        state.lastPosition = loc.clone();
        long idleMillis = nowMillis - state.lastCombatActivityMillis;
        if (!state.rescueTeleportAttempted && idleMillis >= stuckTeleportTimeoutMs) {
            Location rescueTarget = findRescueLocationNearPlayer(state.spawnPoint);
            state.rescueTeleportAttempted = true;
            if (rescueTarget != null && teleportMob(entity, rescueTarget)) {
                Location updated = entity.getLocation();
                state.lastPosition = updated == null ? rescueTarget.clone() : updated.clone();
                Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave
                        + ": teleported unreachable mob " + mobName + " to " + formatLocation(rescueTarget) + ".");
            }
        } else if (state.rescueTeleportAttempted && idleMillis >= stuckRemoveTimeoutMs) {
            entityRemover.run();
            listRemover.run();
            Logger.info("Arena " + arenaDisplayName() + " wave " + currentWave
                    + ": removed stuck/unreachable mob " + mobName + " after " + (idleMillis / 1000L) + "s without combat.");
        }
    }

    private boolean hasNearbyActivePlayer(Location mobLocation) {
        double maxDistanceSq = PLAYER_COMBAT_DISTANCE * PLAYER_COMBAT_DISTANCE;
        for (Player player : players) {
            if (player == null || !player.isOnline() || player.isDead()) continue;
            Location playerLoc = player.getLocation();
            if (playerLoc.getWorld() == null || !playerLoc.getWorld().equals(mobLocation.getWorld())) continue;
            if (playerLoc.distanceSquared(mobLocation) <= maxDistanceSq) return true;
        }
        return false;
    }

    private Location findSafeReturnLocation(Location spawnPoint, Location currentLocation) {
        if (isValidLoadedArenaLocation(spawnPoint)) return spawnPoint.clone();
        Location clamped = container.nearestPositionInside(currentLocation);
        if (isValidLoadedArenaLocation(clamped)) return clamped;
        Location start = container.start();
        if (isValidLoadedArenaLocation(start)) return start;
        return null;
    }

    private Location findRescueLocationNearPlayer(Location spawnPoint) {
        for (Player player : players) {
            if (player == null || !player.isOnline() || player.isDead()) continue;
            Location playerLoc = player.getLocation();
            if (isValidLoadedArenaLocation(playerLoc)) return playerLoc.clone();
        }
        if (isValidLoadedArenaLocation(spawnPoint)) return spawnPoint.clone();
        Location start = container.start();
        if (isValidLoadedArenaLocation(start)) return start;
        return null;
    }

    private boolean isValidLoadedArenaLocation(Location location) {
        return location != null
                && location.getWorld() != null
                && container.contains(location)
                && isChunkLoaded(location);
    }

    private boolean isChunkLoaded(Location location) {
        if (location == null || location.getWorld() == null) return false;
        return location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    private boolean teleportMob(Entity entity, Location target) {
        try {
            if (!entity.teleport(target)) return false;
            Location after = entity.getLocation();
            return container.contains(after, CONTAINMENT_HORIZONTAL_MARGIN, CONTAINMENT_VERTICAL_MARGIN);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private void safeRemoveCustomBoss(CustomBossEntity boss) {
        try {
            boss.remove(RemovalReason.ARENA_RESET);
        } catch (RuntimeException failure) {
            Logger.warn("Could not remove arena boss: " + failure.getMessage());
        }
    }

    private void safeRemoveEntity(Entity entity) {
        try {
            entity.remove();
        } catch (RuntimeException failure) {
            Logger.warn("Could not remove arena entity: " + failure.getMessage());
        }
    }

    private Location defaultSpawnPoint(Object key) {
        if (key instanceof CustomBossEntity boss) {
            try {
                Location spawn = boss.getSpawnLocation();
                if (spawn != null) return spawn;
            } catch (RuntimeException ignored) {
            }
        }
        return container.start();
    }

    private static double currentHealth(Entity entity) {
        return entity instanceof LivingEntity living ? living.getHealth() : 0.0;
    }

    private String arenaDisplayName() {
        return customArenasConfigFields == null ? "arena" : customArenasConfigFields.getFilename();
    }

    private static String bossDisplayName(CustomBossEntity boss) {
        if (boss.getCustomBossesConfigFields() != null && boss.getCustomBossesConfigFields().getFilename() != null)
            return boss.getCustomBossesConfigFields().getFilename();
        return boss.getName() != null ? boss.getName() : "CustomBoss";
    }

    private static String formatLocation(Location location) {
        return String.format(Locale.ROOT, "%.1f,%.1f,%.1f", location.getX(), location.getY(), location.getZ());
    }

    void recordMobDamage(EliteEntity eliteEntity) {
        if (eliteEntity == null) return;
        MobWatchState state = mobWatchStates.get(eliteEntity);
        if (state != null) {
            state.lastCombatActivityMillis = System.currentTimeMillis();
            state.rescueTeleportAttempted = false;
        }
    }

    void recordMobDamage(Object mobKey, long nowMillis) {
        MobWatchState state = mobWatchStates.get(mobKey);
        if (state != null) {
            state.lastCombatActivityMillis = nowMillis;
            state.rescueTeleportAttempted = false;
        }
    }

    void setStuckTimeoutsForTest(long teleportTimeoutMs, long removeTimeoutMs) {
        this.stuckTeleportTimeoutMs = teleportTimeoutMs;
        this.stuckRemoveTimeoutMs = removeTimeoutMs;
    }

    void registerTrackedMobForTest(CustomBossEntity boss, Location spawnPoint, long nowMillis) {
        customBosses.add(boss);
        mobWatchStates.put(boss, new MobWatchState(spawnPoint, boss.getLocation(), currentHealth(boss.getLivingEntity()), nowMillis));
    }

    void registerTrackedEntityForTest(Entity entity, Location spawnPoint, long nowMillis) {
        nonEliteMobsEntities.add(entity);
        mobWatchStates.put(entity, new MobWatchState(spawnPoint, entity.getLocation(), currentHealth(entity), nowMillis));
    }

    void setArenaActiveForTest(int wave) {
        this.currentWave = wave;
        this.arenaState = ArenaState.ACTIVE;
    }

    void setArenaCooldownForTest(int wave) {
        this.currentWave = wave;
        this.arenaState = ArenaState.COOLDOWN;
    }

    public void removeBoss(CustomBossEntity customBossEntity) {
        customBosses.remove(customBossEntity);
        mobWatchStates.remove(customBossEntity);
        advanceWaveIfCleared();
    }

    public void removeBoss(Entity nonEliteEntity) {
        nonEliteMobsEntities.remove(nonEliteEntity);
        mobWatchStates.remove(nonEliteEntity);
        advanceWaveIfCleared();
    }

    private void advanceWaveIfCleared() {
        if (arenaState == ArenaState.ACTIVE && customBosses.isEmpty() && nonEliteMobsEntities.isEmpty()) nextWave();
    }

    // on_spawn runs synchronously, before the successful spawn is added to customBosses.
    private CustomBossEntity spawningBoss;

    @Override
    protected boolean ownsScriptBoss(EliteEntity source) {
        return !resetting && arenaState != ArenaState.IDLE
                && (source == spawningBoss || customBosses.contains(source));
    }

    private boolean spawnBosses() {
        if (arenaWaves.getWaveEntities(currentWave) == null) return false;
        long generation = runGeneration;
        highestArenaMobLevel = -1;
        for (ArenaEntity arenaEntity : arenaWaves.getWaveEntities(currentWave)) {
            if (!arenaEntity.isMythicMob()) {
                CustomBossEntity customBossEntity = CustomBossEntity.createCustomBossEntity(arenaEntity.getBossfile());
                if (customBossEntity == null) {
                    Logger.warn("Failed to generate custom boss " + arenaEntity.getBossfile() + " because the filename was not valid!");
                    return false;
                }
                customBossEntity.setNormalizedCombat();
                customBossEntity.setEliteLoot(false);
                customBossEntity.setVanillaLoot(false);
                customBossEntity.setRandomLoot(false);
                spawningBoss = customBossEntity;
                try {
                    customBossEntity.spawn(container.spawnPoint(arenaEntity.getSpawnPointName()), true);
                } finally {
                    spawningBoss = null;
                }
                if (generation != runGeneration || arenaState == ArenaState.IDLE) {
                    customBossEntity.remove(RemovalReason.OTHER);
                    return false;
                }
                if (customBossEntity.getLevel() > highestArenaMobLevel)
                    highestArenaMobLevel = customBossEntity.getLevel();
                if (!customBossEntity.exists()) {
                    Logger.warn("Arena " + getCustomArenasConfigFields().getArenaName() + " failed to spawn boss " + customBossEntity.getCustomBossesConfigFields().getFilename());
                    customBossEntity.remove(RemovalReason.OTHER);
                    return false;
                } else {
                    customBosses.add(customBossEntity);
                    Location spawnPoint = container.spawnPoint(arenaEntity.getSpawnPointName());
                    mobWatchStates.put(customBossEntity, new MobWatchState(
                            spawnPoint, customBossEntity.getLocation(), currentHealth(customBossEntity.getLivingEntity()), System.currentTimeMillis()));
                }

            } else {
                //MythicMobs integration
                try {
                    Location spawnPoint = container.spawnPoint(arenaEntity.getSpawnPointName());
                    Entity mythicMob = MythicMobsInterface.spawn(spawnPoint, arenaEntity.getBossfile(), arenaEntity.getLevel());
                    if (mythicMob != null && generation == runGeneration && arenaState != ArenaState.IDLE) {
                        nonEliteMobsEntities.add(mythicMob);
                        mobWatchStates.put(mythicMob, new MobWatchState(
                                spawnPoint, mythicMob.getLocation(), currentHealth(mythicMob), System.currentTimeMillis()));
                    } else {
                        if (mythicMob != null) mythicMob.remove();
                        Logger.warn("Failed to spawn MythicMobs entity '" + arenaEntity.getBossfile() + "' at spawn point " + arenaEntity.getSpawnPointName() + " with level " + arenaEntity.getLevel() + " because MythicMobs did not recognize the name of the entity!");
                        return false;
                    }
                } catch (Exception e) {
                    Logger.warn("Failed to spawn MythicMobs entity '" + arenaEntity.getBossfile() + "' at spawn point " + arenaEntity.getSpawnPointName() + " with level " + arenaEntity.getLevel() + " due to a MythicMobs error - there is a high chance mob spawning is being prevented in this area!");
                    return false;
                }
            }
        }
        return !customBosses.isEmpty() || !nonEliteMobsEntities.isEmpty();
    }

    private void doRewards() {
        //Note: here current wave is decreased by 1 because the reward runs at the top of the next wave method.
        //So basically it runs at the start of the wave, hence it should reward whatever the previous wave had.
        ArrayList<Player> validPlayers = new ArrayList<>();
        double minimumDamageThreshold = 0;
        double totalDamage = 0;
        for (Map.Entry<Player, Double> entry : roundDamage.entrySet())
            totalDamage += entry.getValue();

        minimumDamageThreshold = totalDamage * .1;
        for (Map.Entry<Player, Double> entry : roundDamage.entrySet())
            if (entry.getValue() >= minimumDamageThreshold) validPlayers.add(entry.getKey());

        // Only players who dealt at least 10% of the wave's tracked damage are rewarded. A lone player is always
        // rewarded, and so is everyone when no player damage was tracked, since contribution cannot be judged.
        boolean judgeContribution = totalDamage > 0 && super.players.size() > 1;

        super.players.forEach(player -> {
            if (judgeContribution && !validPlayers.contains(player)) return;
            if (highestArenaMobLevel > 0) {
                // Guild rank loot limiter removed
                if (Math.abs(ElitePlayerInventory.getPlayer(player).getFullPlayerTier(true) - highestArenaMobLevel) > ItemSettingsConfig.getLootLevelDifferenceLockout()) {
                    Logger.sendSimpleMessage(player, ItemSettingsConfig.getLevelRangeTooDifferent()
                            .replace("$playerLevel", ElitePlayerInventory.playerInventories.get(player.getUniqueId()).getFullPlayerTier(false) + "")
                            .replace("$bossLevel", highestArenaMobLevel + ""));
                    return;
                }
            }
            customArenasConfigFields.getArenaRewards().arenaReward(player, currentWave - 1, highestArenaMobLevel);
        });
    }

    @Override
    protected void endMatch() {
        super.endMatch();
        arenaState = ArenaState.IDLE;
        //victory state
        if (currentWave > getCustomArenasConfigFields().getWaveCount()) {
            participants.forEach(player -> player.sendTitle(ArenasConfig.getVictoryTitle().replace("$wave", customArenasConfigFields.getWaveCount() + ""), ArenasConfig.getVictorySubtitle().replace("$wave", customArenasConfigFields.getWaveCount() + ""), 20, 20 * 10, 20));
            StringBuilder playerNames = new StringBuilder();
            for (Player player : participants)
                playerNames.append(player.getName()).append(" ");
            Bukkit.getServer().broadcastMessage(ArenasConfig.getVictoryBroadcast().replace("$players", playerNames.toString()).replace("$arenaName", customArenasConfigFields.getArenaName()));
            ArenaCompleteEvent.ArenaCompleteEventHandler.call(this);
        } else
            participants.forEach(player -> player.sendTitle(ArenasConfig.getDefeatTitle().replace("$wave", currentWave + ""), ArenasConfig.getDefeatSubtitle().replace("$wave", currentWave + ""), 20, 20 * 10, 20));

        cancelScheduledTask(endMatchTaskId);
        long endingRun = runGeneration;
        endMatchTaskId = Bukkit.getScheduler().scheduleSyncDelayedTask(MetadataHandler.PLUGIN, () -> {
            endMatchTaskId = -1;
            if (endingRun == runGeneration) destroyMatch();
        }, customArenasConfigFields.getDelayBetweenWaves());
    }

    private long runGeneration;
    private boolean resetting;

    @Override
    protected void destroyMatch() {
        if (resetting) return;
        resetting = true;
        try {
            // Normal teardown still removes the wave before evacuating the players.
            try {
                clearWave();
            } finally {
                super.destroyMatch();
            }
        } finally {
            container.release(this);
            resetting = false;
        }
    }

    @Override
    protected void onReset() {
        super.onReset();
        // MagmaCore resets directly after a failed start, bypassing destroyMatch().
        if (!resetting) clearAbortedRun();
    }

    @Override
    protected void onDestroy() {
        if (!resetting) clearAbortedRun();
    }

    private void clearAbortedRun() {
        resetting = true;
        try {
            clearWave();
        } finally {
            container.release(this);
            resetting = false;
        }
    }

    private void clearWave() {
        runGeneration++;
        cancelArenaTasks();
        arenaState = ArenaState.IDLE;
        currentWave = 0;
        mobWatchStates.clear();
        for (CustomBossEntity boss : new HashSet<>(customBosses)) {
            try {
                boss.remove(RemovalReason.ARENA_RESET);
            } catch (RuntimeException failure) {
                Logger.warn("Could not remove arena boss during reset: " + failure.getMessage());
            }
        }
        customBosses.clear();
        for (Entity entity : new HashSet<>(nonEliteMobsEntities)) {
            try {
                entity.remove();
            } catch (RuntimeException failure) {
                Logger.warn("Could not remove arena entity during reset: " + failure.getMessage());
            }
        }
        nonEliteMobsEntities.clear();
        restoreTemporaryBlocks();
    }

    private boolean isBlockProtectionActive() {
        return !isDefunct() && (state == InstancedRegionState.ONGOING || arenaState != ArenaState.IDLE);
    }

    private void restoreTemporaryBlocks() {
        if (originalTemporaryBlocks.isEmpty()) return;
        World arenaWorld = container.start().getWorld();
        if (arenaWorld == null) {
            originalTemporaryBlocks.clear();
            return;
        }
        for (Map.Entry<BlockCoord, BlockData> entry : originalTemporaryBlocks.entrySet()) {
            BlockCoord coord = entry.getKey();
            Block block = arenaWorld.getBlockAt(coord.x(), coord.y(), coord.z());
            EntityTracker.removeTemporaryBlock(block);
            if (!block.getBlockData().equals(entry.getValue())) {
                block.setBlockData(entry.getValue(), false);
            }
        }
        originalTemporaryBlocks.clear();
    }

    private record BlockCoord(int x, int y, int z) {
        static BlockCoord of(Block block) {
            return new BlockCoord(block.getX(), block.getY(), block.getZ());
        }
    }

    private void cancelArenaTasks() {
        if (watchdogTask != null) {
            watchdogTask.cancel();
            watchdogTask = null;
        }
        cancelScheduledTask(waveSpawnTaskId);
        waveSpawnTaskId = -1;
        cancelScheduledTask(endMatchTaskId);
        endMatchTaskId = -1;
    }

    private static void cancelScheduledTask(int taskId) {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
    }

    private static final class MobWatchState {
        final Location spawnPoint;
        Location lastPosition;
        double lastHealth;
        long lastCombatActivityMillis;
        boolean rescueTeleportAttempted;

        MobWatchState(Location spawnPoint, Location lastPosition, double lastHealth, long nowMillis) {
            this.spawnPoint = spawnPoint == null ? null : spawnPoint.clone();
            this.lastPosition = lastPosition == null ? null : lastPosition.clone();
            this.lastHealth = lastHealth;
            this.lastCombatActivityMillis = nowMillis;
        }
    }

    private enum ArenaState {
        IDLE, COOLDOWN, ACTIVE
    }

    public static class ArenaInstanceEvents implements Listener {
        @EventHandler
        public void onEliteDeath(EliteMobDeathEvent event) {
            if (!(event.getEliteEntity() instanceof CustomBossEntity)) return;
            for (ArenaInstance arenaInstance : arenaInstances.values())
                if (arenaInstance.getCustomBosses().contains((CustomBossEntity) event.getEliteEntity())) {
                    arenaInstance.removeBoss((CustomBossEntity) event.getEliteEntity());
                    return;
                }
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
        public void onEliteDamages(EliteMobDamagedByPlayerEvent event) {
            if (PlayerData.getMatchInstance(event.getPlayer()) == null) return;
            if (!(PlayerData.getMatchInstance(event.getPlayer()) instanceof ArenaInstance arenaInstance)) return;
            arenaInstance.getRoundDamage().merge(event.getPlayer(), event.getDamage(), Double::sum);
            arenaInstance.recordMobDamage(event.getEliteMobEntity());
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
        public void onEntityChangeBlock(EntityChangeBlockEvent event) {
            if (event.getEntity() instanceof Player) return;
            ArenaInstance arena = findActiveArenaAt(event.getBlock().getLocation());
            if (arena == null) return;
            event.setCancelled(true);
            Logger.info("Blocked entity block change (" + event.getEntity().getType().name()
                    + " -> " + event.getTo().name() + ") inside active arena "
                    + arena.getCustomArenasConfigFields().getFilename() + ".");
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
        public void onEntityExplode(EntityExplodeEvent event) {
            if (event.getEntity() instanceof Player) return;
            int removed = stripActiveArenaBlocks(event.blockList());
            if (removed > 0) {
                Logger.info("Blocked " + removed + " block(s) from entity explosion ("
                        + event.getEntity().getType().name() + ") inside active arena.");
            }
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
        public void onBlockExplode(BlockExplodeEvent event) {
            int removed = stripActiveArenaBlocks(event.blockList());
            if (removed > 0) {
                Logger.info("Blocked " + removed + " block(s) from block explosion inside active arena.");
            }
        }

        @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
        public void onEliteExplosion(EliteExplosionEvent event) {
            int removed = 0;
            Iterator<BlockState> iterator = event.getBlockStates().iterator();
            while (iterator.hasNext()) {
                BlockState state = iterator.next();
                if (state != null && isActiveArenaLocation(state.getLocation())) {
                    iterator.remove();
                    removed++;
                }
            }
            if (removed > 0) {
                if (event.getBlockStates().isEmpty()) {
                    event.setCancelled(true);
                }
                Logger.info("Blocked " + removed + " block(s) from elite explosion inside active arena.");
            }
        }

        private static int stripActiveArenaBlocks(List<Block> blocks) {
            int removed = 0;
            Iterator<Block> iterator = blocks.iterator();
            while (iterator.hasNext()) {
                Block block = iterator.next();
                if (block != null && isActiveArenaLocation(block.getLocation())) {
                    iterator.remove();
                    removed++;
                }
            }
            return removed;
        }
    }

    /**
     * Drains pendingArenas as worlds come online. Fixes the "Invalid arena
     * name!" symptom on first server start where arena worlds (Multiverse or
     * just slow startup) aren't loaded yet when EliteMobs's
     * {@code asyncInitialization} runs, and the arena was therefore silently
     * skipped instead of being registered.
     */
    public static class ArenaInstanceLoader implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onWorldLoad(WorldLoadEvent event) {
            String worldKey = event.getWorld().getName().toLowerCase(Locale.ROOT);
            List<CustomArenasConfigFields> pending = pendingArenas.remove(worldKey);
            if (pending == null || pending.isEmpty()) return;
            for (CustomArenasConfigFields fields : pending) {
                // initializeArena re-parses locations; the world is now resolvable,
                // so the second pass will succeed and the arena lands in arenaInstances.
                initializeArena(fields);
            }
        }
    }
}
