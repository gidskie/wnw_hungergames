package com.hungergames;

import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class HungerGamesPlugin extends JavaPlugin {
    private ArenaManager arenas;
    private StatsManager stats;
    private Loot loot;
    private Lobby lobby;
    private final Map<String, Game> games = new HashMap<>();
    private final Map<UUID, Game> playerGames = new HashMap<>();
    private final Map<UUID, GameMode> lockedModes = new HashMap<>();
    private String lastArena;

    /** True only while we spawn a Mutt/horde mob, so other plugins' (e.g. Multiverse) monster blocking can be overridden. */
    public boolean muttSpawning;

    @Override
    public void onEnable() {
        boolean hadConfig = new java.io.File(getDataFolder(), "config.yml").exists();
        saveDefaultConfig();
        ConfigUpdater.update(this, hadConfig);
        reloadConfig();
        Msg.init(getConfig());
        loot = new Loot(getConfig(), getLogger());
        arenas = new ArenaManager(this);
        arenas.load();
        stats = new StatsManager(this);
        stats.load();
        lobby = new Lobby(this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                PapiExpansion.hook(this);
                getLogger().info("PlaceholderAPI found - %hungergames_*% placeholders registered.");
            } catch (Throwable t) {
                getLogger().warning("Could not register the PlaceholderAPI expansion: " + t.getMessage());
            }
        }
        getServer().getPluginManager().registerEvents(new GameListener(this), this);
        HGCommand cmd = new HGCommand(this);
        PluginCommand pc = getCommand("hg");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }
    }

    @Override
    public void onDisable() {
        if (lobby != null) lobby.shutdown();
        for (Game g : new ArrayList<>(games.values())) g.shutdown();
        games.clear();
        if (stats != null) stats.save();
    }

    public void reload() {
        reloadConfig();
        Msg.init(getConfig());
        loot = new Loot(getConfig(), getLogger());
    }

    public ArenaManager arenas() { return arenas; }
    public StatsManager stats() { return stats; }
    public Loot loot() { return loot; }
    public Lobby lobby() { return lobby; }
    public Collection<Game> games() { return games.values(); }

    public String lastArena() { return lastArena; }
    public void setLastArena(String name) { this.lastArena = name; }

    /** Sets the game mode and keeps it locked against other plugins (Multiverse enforcing a world game mode, etc.). */
    public void lockMode(Player p, GameMode mode) {
        lockedModes.put(p.getUniqueId(), mode);
        p.setGameMode(mode);
    }
    public void unlockMode(UUID id) { lockedModes.remove(id); }
    public GameMode lockedMode(UUID id) { return lockedModes.get(id); }

    public Game gameFor(Arena a) {
        return games.computeIfAbsent(a.name.toLowerCase(), k -> new Game(this, a));
    }

    public Game existingGame(String arena) {
        return games.get(arena.toLowerCase());
    }

    /** Drops an idle game object so arena edits (world, spawns...) are picked up. Returns false if busy. */
    public boolean dropIdleGame(String arena) {
        Game g = games.get(arena.toLowerCase());
        if (g == null) return true;
        if (!g.isIdle()) return false;
        g.shutdown();
        games.remove(arena.toLowerCase());
        return true;
    }

    /** True while a match (or its map reset) is using this world's border and blocks. */
    public boolean worldBusy(World w) {
        for (Game g : games.values()) if (g.world() == w && g.isBusy()) return true;
        return false;
    }

    public Game gameOf(UUID id) { return playerGames.get(id); }
    public void register(UUID id, Game g) { playerGames.put(id, g); }
    public void unregister(UUID id) {
        playerGames.remove(id);
        lockedModes.remove(id);
    }

    public Game gameInWorld(World w) {
        for (Game g : games.values()) if (g.world() == w && g.isActiveMap()) return g;
        return null;
    }
}
