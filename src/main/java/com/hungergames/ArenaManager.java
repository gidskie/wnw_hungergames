package com.hungergames;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ArenaManager {
    private final HungerGamesPlugin plugin;
    private final File file;
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    /** The shared waiting lobby every player joins first. */
    public Location mainLobby;

    public ArenaManager(HungerGamesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "arenas.yml");
    }

    public void load() {
        arenas.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        mainLobby = y.getLocation("lobby");
        ConfigurationSection root = y.getConfigurationSection("arenas");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s != null) arenas.put(key.toLowerCase(), Arena.load(key, s));
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("lobby", mainLobby);
        for (Arena a : arenas.values()) a.save(y.createSection("arenas." + a.name));
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save arenas.yml: " + ex.getMessage());
        }
    }

    public Arena get(String name) {
        return name == null ? null : arenas.get(name.toLowerCase());
    }

    public Arena create(String name) {
        Arena a = new Arena(name);
        arenas.put(name.toLowerCase(), a);
        save();
        return a;
    }

    public boolean delete(String name) {
        boolean r = arenas.remove(name.toLowerCase()) != null;
        if (r) save();
        return r;
    }

    public Collection<Arena> all() {
        return arenas.values();
    }
}
