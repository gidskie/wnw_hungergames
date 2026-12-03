package com.hungergames;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class StatsManager {
    public static final class Stats {
        public String name = "?";
        public int kills, deaths, wins, games;
        public long survivalTotal, survivalBest;
    }

    private final HungerGamesPlugin plugin;
    private final File file;
    private final Map<UUID, Stats> map = new HashMap<>();

    public StatsManager(HungerGamesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
    }

    public void load() {
        map.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("players");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(k);
            if (s == null) continue;
            try {
                Stats st = new Stats();
                st.name = s.getString("name", "?");
                st.kills = s.getInt("kills");
                st.deaths = s.getInt("deaths");
                st.wins = s.getInt("wins");
                st.games = s.getInt("games");
                st.survivalTotal = s.getLong("survival-total");
                st.survivalBest = s.getLong("survival-best");
                map.put(UUID.fromString(k), st);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Stats> e : map.entrySet()) {
            String p = "players." + e.getKey();
            Stats s = e.getValue();
            y.set(p + ".name", s.name);
            y.set(p + ".kills", s.kills);
            y.set(p + ".deaths", s.deaths);
            y.set(p + ".wins", s.wins);
            y.set(p + ".games", s.games);
            y.set(p + ".survival-total", s.survivalTotal);
            y.set(p + ".survival-best", s.survivalBest);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save stats.yml: " + ex.getMessage());
        }
    }

    public Stats get(UUID id) {
        return map.get(id);
    }

    public void record(UUID id, String name, int kills, int survivedSeconds, boolean won, boolean died) {
        Stats s = map.computeIfAbsent(id, k -> new Stats());
        s.name = name;
        s.kills += kills;
        s.games++;
        if (won) s.wins++;
        if (died) s.deaths++;
        s.survivalTotal += survivedSeconds;
        s.survivalBest = Math.max(s.survivalBest, survivedSeconds);
    }

    public static long value(Stats s, String type) {
        return switch (type) {
            case "wins" -> s.wins;
            case "survival" -> s.survivalBest;
            case "games" -> s.games;
            case "deaths" -> s.deaths;
            default -> s.kills;
        };
    }

    public List<Map.Entry<UUID, Stats>> top(String type, int limit) {
        List<Map.Entry<UUID, Stats>> list = new ArrayList<>(map.entrySet());
        list.sort((a, b) -> Long.compare(value(b.getValue(), type), value(a.getValue(), type)));
        return list.size() > limit ? list.subList(0, limit) : list;
    }
}
