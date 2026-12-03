package com.hungergames;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;

public final class HGCommand implements CommandExecutor, TabCompleter {
    private static final List<String> TOP_TYPES = List.of("kills", "wins", "survival", "games", "deaths");
    private final HungerGamesPlugin plugin;

    public HGCommand(HungerGamesPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission("hungergames.admin")) return true;
        Msg.send(s, "<red>You do not have permission to do that.");
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 0) {
            help(s);
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "join" -> join(s);
            case "setlobby" -> setLobby(s);
            case "leave" -> leave(s);
            case "spectate", "spec" -> spectate(s, a);
            case "top", "leaderboard", "lb" -> top(s, a);
            case "stats" -> stats(s, a);
            case "list" -> list(s);
            case "start" -> control(s, a, true);
            case "stop" -> control(s, a, false);
            case "reload" -> {
                if (admin(s)) {
                    plugin.reload();
                    Msg.send(s, "<green>Config reloaded.");
                }
            }
            case "arena" -> arena(s, a);
            default -> help(s);
        }
        return true;
    }

    private void help(CommandSender s) {
        Msg.send(s, "<yellow>/hg join<gray> - join the waiting lobby (a random arena is picked when it starts)");
        Msg.send(s, "<yellow>/hg leave<gray> - leave your game");
        Msg.send(s, "<yellow>/hg spectate [arena]<gray> - watch a game");
        Msg.send(s, "<yellow>/hg top [kills|wins|survival|games|deaths]<gray> - leaderboard");
        Msg.send(s, "<yellow>/hg stats [player]<gray> - your stats");
        Msg.send(s, "<yellow>/hg list<gray> - arenas");
        if (s.hasPermission("hungergames.admin")) {
            Msg.send(s, "<red>/hg start|stop [arena]<gray>, <red>/hg setlobby<gray>, <red>/hg reload<gray>, <red>/hg arena ...");
        }
    }

    // ---------------------------------------------------------------- player commands

    private void join(CommandSender s) {
        if (!(s instanceof Player p)) {
            Msg.send(s, "<red>Players only.");
            return;
        }
        if (plugin.gameOf(p.getUniqueId()) != null || plugin.lobby().has(p.getUniqueId())) {
            Msg.send(p, "<red>You are already in a game. Use <yellow>/hg leave</yellow> first.");
            return;
        }
        String err = plugin.lobby().join(p);
        if (err != null) Msg.send(p, err);
    }

    private void leave(CommandSender s) {
        if (!(s instanceof Player p)) return;
        if (plugin.lobby().has(p.getUniqueId())) {
            plugin.lobby().leave(p);
            return;
        }
        Game g = plugin.gameOf(p.getUniqueId());
        if (g == null) {
            Msg.send(p, "<red>You are not in a game.");
            return;
        }
        g.leave(p);
        Msg.send(p, "<gray>You left the game.");
    }

    private void setLobby(CommandSender s) {
        if (!admin(s)) return;
        if (!(s instanceof Player p)) {
            Msg.send(s, "<red>Players only.");
            return;
        }
        plugin.arenas().mainLobby = p.getLocation().clone();
        plugin.arenas().save();
        Msg.send(p, "<green>Waiting lobby set.");
    }

    private void spectate(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) {
            Msg.send(s, "<red>Players only.");
            return;
        }
        if (plugin.gameOf(p.getUniqueId()) != null || plugin.lobby().has(p.getUniqueId())) {
            Msg.send(p, "<red>You are already in a game.");
            return;
        }
        Game target = null;
        if (a.length > 1) {
            Arena ar = plugin.arenas().get(a[1]);
            if (ar != null) target = plugin.gameFor(ar);
        } else {
            for (Game g : plugin.games()) {
                if (g.isActiveMap()) {
                    target = g;
                    break;
                }
            }
            if (target == null) {
                for (Arena ar : plugin.arenas().all()) {
                    if (ar.center != null) {
                        target = plugin.gameFor(ar);
                        break;
                    }
                }
            }
        }
        if (target == null) {
            Msg.send(p, "<red>No game to spectate.");
            return;
        }
        String err = target.spectate(p);
        if (err != null) Msg.send(p, err);
        else Msg.send(p, "<gray>You are now spectating. Use <yellow>/hg leave</yellow> to return.");
    }

    private void top(CommandSender s, String[] a) {
        String type = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "kills";
        if (!TOP_TYPES.contains(type)) {
            Msg.send(s, "<red>Types: <white>" + String.join(", ", TOP_TYPES));
            return;
        }
        Msg.send(s, "<gold><bold>Top 10 - " + type);
        List<Map.Entry<UUID, StatsManager.Stats>> list = plugin.stats().top(type, 10);
        if (list.isEmpty()) {
            Msg.send(s, "<gray>No games have been played yet.");
            return;
        }
        int rank = 1;
        for (Map.Entry<UUID, StatsManager.Stats> e : list) {
            long v = StatsManager.value(e.getValue(), type);
            String shown = type.equals("survival") ? (v / 60) + "m " + (v % 60) + "s" : String.valueOf(v);
            Msg.send(s, "<gray>" + rank++ + ". <white>" + Msg.esc(e.getValue().name) + " <dark_gray>- <yellow>" + shown);
        }
    }

    private void stats(CommandSender s, String[] a) {
        UUID id = null;
        String name = null;
        if (a.length > 1) {
            OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(a[1]);
            if (op != null) {
                id = op.getUniqueId();
                name = op.getName();
            }
        } else if (s instanceof Player p) {
            id = p.getUniqueId();
            name = p.getName();
        }
        StatsManager.Stats st = id == null ? null : plugin.stats().get(id);
        if (st == null) {
            Msg.send(s, "<red>No stats found.");
            return;
        }
        Msg.send(s, "<gold><bold>Stats for <white>" + Msg.esc(name == null ? st.name : name));
        Msg.send(s, "<gray>Games: <white>" + st.games + " <gray>Wins: <green>" + st.wins + " <gray>Kills: <red>" + st.kills
                + " <gray>Deaths: <white>" + st.deaths);
        Msg.send(s, "<gray>Longest survival: <white>" + (st.survivalBest / 60) + "m " + (st.survivalBest % 60) + "s"
                + " <gray>| Total survived: <white>" + (st.survivalTotal / 60) + "m");
    }

    private void list(CommandSender s) {
        Msg.send(s, "<gold>Lobby: <white>" + plugin.lobby().size() + " <gray>waiting");
        if (plugin.arenas().all().isEmpty()) {
            Msg.send(s, "<gray>No arenas created yet.");
            return;
        }
        for (Arena a : plugin.arenas().all()) {
            Game g = plugin.existingGame(a.name);
            String st = g == null ? "WAITING" : g.state().name();
            int n = g == null ? 0 : g.tributeCount();
            Msg.send(s, "<yellow>" + Msg.esc(a.name) + " <gray>- " + (a.ready() ? "<green>ready" : "<red>incomplete")
                    + " <gray>| " + st + " <gray>| players: <white>" + n + "<gray>/<white>" + a.spawns.size());
        }
    }

    private void control(CommandSender s, String[] a, boolean start) {
        if (!admin(s)) return;
        if (start) {
            plugin.lobby().forceStart();
            Msg.send(s, "<green>Lobby countdown shortened - a random arena will be chosen.");
            return;
        }
        Game g = null;
        if (a.length > 1) {
            Arena ar = plugin.arenas().get(a[1]);
            if (ar != null) g = plugin.existingGame(ar.name);
        } else if (s instanceof Player p) {
            g = plugin.gameOf(p.getUniqueId());
        }
        if (g == null) {
            Msg.send(s, "<red>No such game. Specify an arena that has players.");
            return;
        }
        g.forceStop();
        Msg.send(s, "<green>Game stopped.");
    }

    // ---------------------------------------------------------------- arena setup

    private void arenaHelp(CommandSender s) {
        Msg.send(s, "<yellow>/hg arena <create|delete|setspectate|setcenter|setborder|setfinalborder|addspawn|clearspawns|pos1|pos2|scan|info> <name>");
        Msg.send(s, "<yellow>/hg arena list");
    }

    private void arena(CommandSender s, String[] a) {
        if (!admin(s)) return;
        if (a.length < 2) {
            arenaHelp(s);
            return;
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            list(s);
            return;
        }
        if (a.length < 3) {
            arenaHelp(s);
            return;
        }
        String name = a[2];
        ArenaManager am = plugin.arenas();
        if (sub.equals("create")) {
            if (am.get(name) != null) {
                Msg.send(s, "<red>That arena already exists.");
                return;
            }
            am.create(name);
            Msg.send(s, "<green>Arena <white>" + Msg.esc(name) + "<green> created. Now set the center, spawns, pos1/pos2 and scan.");
            return;
        }
        Arena ar = am.get(name);
        if (ar == null) {
            Msg.send(s, "<red>Unknown arena.");
            return;
        }
        if (sub.equals("delete")) {
            if (!plugin.dropIdleGame(ar.name)) {
                Msg.send(s, "<red>A game is running in that arena.");
                return;
            }
            am.delete(name);
            Msg.send(s, "<green>Arena deleted.");
            return;
        }
        if (sub.equals("setborder") || sub.equals("setfinalborder")) {
            if (a.length < 4) {
                Msg.send(s, "<red>Usage: <yellow>/hg arena " + sub + " <name> <size|auto>");
                return;
            }
            Game running = plugin.existingGame(ar.name);
            if (running != null && running.isBusy()) {
                Msg.send(s, "<red>Wait until the game in that arena is finished.");
                return;
            }
            double v = 0;
            if (!a[3].equalsIgnoreCase("auto")) {
                try {
                    v = Double.parseDouble(a[3]);
                } catch (NumberFormatException ex) {
                    Msg.send(s, "<red>That is not a number.");
                    return;
                }
                if (v < 5) {
                    Msg.send(s, "<red>The size must be at least 5 (or <yellow>auto</yellow>).");
                    return;
                }
            }
            if (sub.equals("setborder")) ar.borderSize = v;
            else ar.borderFinal = v;
            am.save();
            Msg.send(s, "<green>" + (sub.equals("setborder") ? "Start" : "Final") + " border size for <white>" + Msg.esc(ar.name)
                    + "<green>: <white>" + (v > 0 ? String.valueOf((int) v) : "auto") + "<green>. It closes around the arena center.");
            return;
        }
        if (sub.equals("info")) {
            double r = plugin.getConfig().getDouble("cornucopia.radius", 12);
            int corn = 0;
            if (ar.center != null) {
                for (Location l : ar.chests) {
                    double dx = l.getX() - ar.center.getX(), dz = l.getZ() - ar.center.getZ();
                    if (dx * dx + dz * dz <= r * r) corn++;
                }
            }
            Msg.send(s, "<yellow>" + Msg.esc(ar.name) + "<gray>: center " + yn(ar.center)
                    + ", spectate " + yn(ar.spectate) + ", bounds " + (ar.hasBounds() ? "<green>yes" : "<red>no")
                    + "<gray>, border <white>" + (ar.borderSize > 0 ? String.valueOf((int) ar.borderSize) : "auto")
                    + "<gray>, spawns <white>" + ar.spawns.size() + "<gray>, chests <white>" + ar.chests.size()
                    + " <gray>(cornucopia <white>" + corn + "<gray>)");
            return;
        }
        if (!(s instanceof Player p)) {
            Msg.send(s, "<red>Players only.");
            return;
        }
        if (!plugin.dropIdleGame(ar.name)) {
            Msg.send(s, "<red>Wait until the game in that arena is finished.");
            return;
        }
        Location loc = p.getLocation();
        switch (sub) {
            case "setspectate" -> {
                ar.spectate = loc.clone();
                Msg.send(s, "<green>Spectator spot set.");
            }
            case "setcenter" -> {
                ar.center = loc.clone();
                Msg.send(s, "<green>Center (border + cornucopia) set.");
            }
            case "addspawn" -> {
                Location l = loc.clone();
                l.setX(l.getBlockX() + 0.5);
                l.setZ(l.getBlockZ() + 0.5);
                ar.spawns.add(l);
                Msg.send(s, "<green>Spawn #" + ar.spawns.size() + " added.");
            }
            case "clearspawns" -> {
                ar.spawns.clear();
                Msg.send(s, "<green>Spawns cleared.");
            }
            case "pos1" -> {
                ar.pos1 = loc.clone();
                Msg.send(s, "<green>Position 1 set.");
            }
            case "pos2" -> {
                ar.pos2 = loc.clone();
                Msg.send(s, "<green>Position 2 set.");
            }
            case "scan" -> scan(p, ar);
            default -> {
                arenaHelp(s);
                return;
            }
        }
        am.save();
    }

    private static String yn(Location l) {
        return l == null ? "<red>no<gray>" : "<green>yes<gray>";
    }

    private void scan(Player p, Arena ar) {
        if (!ar.hasBounds() || ar.world() == null) {
            Msg.send(p, "<red>Set pos1 and pos2 (and the center) first.");
            return;
        }
        World w = ar.world();
        int minX = Math.min(ar.pos1.getBlockX(), ar.pos2.getBlockX()), maxX = Math.max(ar.pos1.getBlockX(), ar.pos2.getBlockX());
        int minZ = Math.min(ar.pos1.getBlockZ(), ar.pos2.getBlockZ()), maxZ = Math.max(ar.pos1.getBlockZ(), ar.pos2.getBlockZ());
        ar.chests.clear();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                Chunk ch = w.getChunkAt(cx, cz);
                for (BlockState st : ch.getTileEntities(false)) {
                    if (!(st instanceof Chest || st instanceof Barrel)) continue;
                    Location l = st.getLocation();
                    if (ar.contains(l, 0)) ar.chests.add(l);
                }
            }
        }
        Msg.send(p, "<green>Registered <white>" + ar.chests.size() + "<green> loot chests/barrels.");
    }

    // ---------------------------------------------------------------- tab complete

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("join", "leave", "spectate", "top", "stats", "list"));
            if (s.hasPermission("hungergames.admin")) out.addAll(List.of("start", "stop", "reload", "arena", "setlobby"));
        } else if (a.length == 2) {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "spectate", "spec", "stop" -> plugin.arenas().all().forEach(x -> out.add(x.name));
                case "top" -> out.addAll(TOP_TYPES);
                case "arena" -> out.addAll(List.of("create", "delete", "setspectate", "setcenter", "setborder", "setfinalborder",
                        "addspawn", "clearspawns", "pos1", "pos2", "scan", "info", "list"));
                default -> { }
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("arena")) {
            plugin.arenas().all().forEach(x -> out.add(x.name));
        } else if (a.length == 4 && a[0].equalsIgnoreCase("arena")
                && (a[1].equalsIgnoreCase("setborder") || a[1].equalsIgnoreCase("setfinalborder"))) {
            out.add("auto");
        }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
