package com.magmaguy.elitemobs.instanced.arena;

import com.magmaguy.elitemobs.config.customarenas.CustomArenasConfigFields;
import com.magmaguy.elitemobs.instanced.MatchInstance;
import com.magmaguy.elitemobs.utils.ConfigurationLocation;
import com.magmaguy.magmacore.scripting.zones.Cylinder;
import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** One physical arena. Run definitions share its geometry and its {@link ArenaLock}, which other arenas may join. */
public final class ArenaContainer {
    private final Location corner1;
    private final Location corner2;
    private final Location start;
    private final Location exit;
    private final Location lobby;
    private final Cylinder cylinder;
    private final Map<String, Location> spawnPoints;
    private final ArenaLock lock;

    ArenaContainer(CustomArenasConfigFields fields, Location corner1, Location corner2,
                   Location start, Location exit) {
        this(fields, corner1, corner2, start, exit, new ArenaLock());
    }

    ArenaContainer(CustomArenasConfigFields fields, Location corner1, Location corner2,
                   Location start, Location exit, ArenaLock lock) {
        this.lock = Objects.requireNonNull(lock);
        this.corner1 = corner1.clone();
        this.corner2 = corner2.clone();
        this.start = start.clone();
        this.exit = exit.clone();
        this.lobby = fields.getTeleportLocation() == null ? null : fields.getTeleportLocation().clone();
        if (!Objects.equals(corner1.getWorld(), corner2.getWorld())
                || !Objects.equals(corner1.getWorld(), start.getWorld()))
            throw new IllegalArgumentException("Arena corners and start must belong to the same world");
        double minY = Math.min(corner1.getY(), corner2.getY());
        cylinder = fields.isCylindricalArena() ? new Cylinder(
                new Vector((corner1.getX() + corner2.getX()) / 2, minY,
                        (corner1.getZ() + corner2.getZ()) / 2),
                Math.abs(corner1.getX() - corner2.getX()) / 2,
                Math.abs(corner1.getY() - corner2.getY())) : null;
        Map<String, Location> points = new LinkedHashMap<>();
        for (String entry : fields.getSpawnPoints()) {
            String name = null;
            Location location = null;
            for (String part : entry.split(":")) {
                String[] pair = part.split("=", 2);
                if (pair.length != 2) continue;
                if (pair[0].equalsIgnoreCase("name")) name = pair[1];
                if (pair[0].equalsIgnoreCase("location")) location = ConfigurationLocation.serialize(pair[1]);
            }
            if (name == null || location == null || !Objects.equals(start.getWorld(), location.getWorld()))
                throw new IllegalArgumentException("Invalid arena spawn point: " + entry);
            points.put(name, location);
        }
        spawnPoints = Map.copyOf(points);
    }

    public Location start() { return start.clone(); }
    public Location exit() { return exit.clone(); }
    public Location lobby() { return lobby == null ? null : lobby.clone(); }
    public Location spawnPoint(String name) {
        Location point = spawnPoints.get(name);
        return point == null ? null : point.clone();
    }

    public boolean contains(Location location) {
        return contains(location, 0.0, 0.0);
    }

    /**
     * Checks whether {@code location} is inside the arena bounds expanded by the given margins.
     * Used by the arena watchdog so mobs knocked onto a wall are not jitter-teleported while
     * mobs that escape outside the arena are still caught.
     */
    public boolean contains(Location location, double horizontalMargin, double verticalMargin) {
        if (location == null || location.getWorld() == null || !Objects.equals(start.getWorld(), location.getWorld()))
            return false;
        if (cylinder != null && horizontalMargin == 0.0 && verticalMargin == 0.0)
            return cylinder.contains(location);
        double minY = Math.min(corner1.getY(), corner2.getY()) - verticalMargin;
        double maxY = Math.max(corner1.getY(), corner2.getY()) + verticalMargin;
        if (location.getY() < minY || location.getY() > maxY) return false;
        if (cylinder != null) {
            double centerX = (corner1.getX() + corner2.getX()) / 2.0;
            double centerZ = (corner1.getZ() + corner2.getZ()) / 2.0;
            double radius = Math.max(0.0, Math.abs(corner1.getX() - corner2.getX()) / 2.0 + horizontalMargin);
            double dx = location.getX() - centerX;
            double dz = location.getZ() - centerZ;
            return dx * dx + dz * dz <= radius * radius;
        }
        double minX = Math.min(corner1.getX(), corner2.getX()) - horizontalMargin;
        double maxX = Math.max(corner1.getX(), corner2.getX()) + horizontalMargin;
        double minZ = Math.min(corner1.getZ(), corner2.getZ()) - horizontalMargin;
        double maxZ = Math.max(corner1.getZ(), corner2.getZ()) + horizontalMargin;
        return location.getX() >= minX && location.getX() <= maxX
                && location.getZ() >= minZ && location.getZ() <= maxZ;
    }

    /**
     * Returns the nearest position strictly inside this container's bounds, or {@link #start()}
     * when {@code location} is null or in another world.
     */
    public Location nearestPositionInside(Location location) {
        if (location == null || location.getWorld() == null || !Objects.equals(start.getWorld(), location.getWorld()))
            return start.clone();
        double minY = Math.min(corner1.getY(), corner2.getY());
        double maxY = Math.max(corner1.getY(), corner2.getY());
        double y = (maxY - minY >= 1.5)
                ? clamp(location.getY(), minY + 0.5, maxY - 1.0)
                : (minY + maxY) / 2.0;
        double x = location.getX();
        double z = location.getZ();
        if (cylinder != null) {
            double centerX = (corner1.getX() + corner2.getX()) / 2.0;
            double centerZ = (corner1.getZ() + corner2.getZ()) / 2.0;
            double safeRadius = Math.max(0.0, Math.abs(corner1.getX() - corner2.getX()) / 2.0 - 0.5);
            double dx = x - centerX;
            double dz = z - centerZ;
            double distSq = dx * dx + dz * dz;
            if (distSq > safeRadius * safeRadius && distSq > 0.0) {
                double scale = safeRadius / Math.sqrt(distSq);
                x = centerX + dx * scale;
                z = centerZ + dz * scale;
            }
        } else {
            double minX = Math.min(corner1.getX(), corner2.getX());
            double maxX = Math.max(corner1.getX(), corner2.getX());
            double minZ = Math.min(corner1.getZ(), corner2.getZ());
            double maxZ = Math.max(corner1.getZ(), corner2.getZ());
            x = (maxX - minX >= 1.0) ? clamp(x, minX + 0.5, maxX - 0.5) : (minX + maxX) / 2.0;
            z = (maxZ - minZ >= 1.0) ? clamp(z, minZ + 0.5, maxZ - 0.5) : (minZ + maxZ) / 2.0;
        }
        return new Location(start.getWorld(), x, y, z, location.getYaw(), location.getPitch());
    }

    public boolean availableTo(MatchInstance run) { return lock.availableTo(run); }
    public boolean occupied() { return lock.occupied(); }
    public boolean acquire(MatchInstance run) { return lock.acquire(run); }
    public void release(MatchInstance run) { lock.release(run); }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
