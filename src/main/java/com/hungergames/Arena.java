package com.hungergames;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

public final class Arena {
    public final String name;
    public Location lobby, spectate, center, pos1, pos2;
    /** 0 = automatic (largest square around the center that fits pos1/pos2, else config). */
    public double borderSize, borderFinal;
    public final List<Location> spawns = new ArrayList<>();
    public final List<Location> chests = new ArrayList<>();

    public Arena(String name) {
        this.name = name;
    }

    public World world() {
        if (center != null) return center.getWorld();
        if (lobby != null) return lobby.getWorld();
        return null;
    }

    public boolean ready() {
        return center != null && spawns.size() >= 2;
    }

    public boolean hasBounds() {
        return pos1 != null && pos2 != null;
    }

    public boolean contains(Location l, double fallbackRadius) {
        World w = world();
        if (w == null || l.getWorld() != w) return false;
        if (hasBounds()) {
            double minX = Math.min(pos1.getBlockX(), pos2.getBlockX());
            double maxX = Math.max(pos1.getBlockX(), pos2.getBlockX()) + 1;
            double minY = Math.min(pos1.getBlockY(), pos2.getBlockY());
            double maxY = Math.max(pos1.getBlockY(), pos2.getBlockY()) + 1;
            double minZ = Math.min(pos1.getBlockZ(), pos2.getBlockZ());
            double maxZ = Math.max(pos1.getBlockZ(), pos2.getBlockZ()) + 1;
            return l.getX() >= minX && l.getX() < maxX && l.getY() >= minY && l.getY() < maxY
                    && l.getZ() >= minZ && l.getZ() < maxZ;
        }
        if (center == null) return false;
        double dx = l.getX() - center.getX();
        double dz = l.getZ() - center.getZ();
        return dx * dx + dz * dz <= fallbackRadius * fallbackRadius;
    }

    public void save(ConfigurationSection s) {
        s.set("lobby", lobby);
        s.set("spectate", spectate);
        s.set("center", center);
        s.set("pos1", pos1);
        s.set("pos2", pos2);
        s.set("spawns", spawns);
        s.set("chests", chests);
        s.set("border-size", borderSize);
        s.set("border-final", borderFinal);
    }

    public static Arena load(String name, ConfigurationSection s) {
        Arena a = new Arena(name);
        a.lobby = s.getLocation("lobby");
        a.spectate = s.getLocation("spectate");
        a.center = s.getLocation("center");
        a.pos1 = s.getLocation("pos1");
        a.pos2 = s.getLocation("pos2");
        a.borderSize = s.getDouble("border-size", 0);
        a.borderFinal = s.getDouble("border-final", 0);
        for (Object o : s.getList("spawns", List.of())) if (o instanceof Location l) a.spawns.add(l);
        for (Object o : s.getList("chests", List.of())) if (o instanceof Location l) a.chests.add(l);
        return a;
    }
}
