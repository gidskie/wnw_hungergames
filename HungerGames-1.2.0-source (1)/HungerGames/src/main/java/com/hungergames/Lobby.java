package com.hungergames;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The shared waiting lobby. Players get hotbar items (vote map, vote mode, leave). When the countdown ends
 * the votes are counted, a map and a mode are chosen and the queue moves into the winning arena.
 */
public final class Lobby {
    private static final String RANDOM = "random";

    private final HungerGamesPlugin plugin;
    private final LobbyItems items;
    private final Map<UUID, PlayerSnapshot> queue = new LinkedHashMap<>();
    private final Map<UUID, String> mapVotes = new HashMap<>();
    private final Map<UUID, Boolean> modeVotes = new HashMap<>();
    private final Scoreboard board;
    private final Objective sidebar;
    private final List<String> entries = new ArrayList<>();
    private final BukkitTask loop;
    private boolean counting, forced, noArenaWarned;
    private int countdown;

    private record MapResult(Arena arena, int votes, boolean random, boolean noVotes, String breakdown) {}

    private record ModeResult(boolean teams, int teamVotes, int soloVotes, boolean noVotes) {}

    public Lobby(HungerGamesPlugin plugin) {
        this.plugin = plugin;
        this.items = new LobbyItems(plugin);
        this.board = Bukkit.getScoreboardManager().getNewScoreboard();
        this.sidebar = board.registerNewObjective("hglobby", Criteria.DUMMY, Msg.mm("<yellow><bold>HUNGER GAMES"));
        this.sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        this.loop = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public boolean has(UUID id) { return queue.containsKey(id); }
    public int size() { return queue.size(); }

    private boolean mapVoting() { return plugin.getConfig().getBoolean("voting.map", true); }
    private boolean modeVoting() { return plugin.getConfig().getBoolean("voting.mode", true); }

    private void clearVotes(UUID id) {
        mapVotes.remove(id);
        modeVotes.remove(id);
    }

    // ------------------------------------------------------------------ joining / leaving

    /** @return null on success, otherwise an error message. */
    public String join(Player p) {
        if (plugin.arenas().mainLobby == null) return "<red>The waiting lobby has not been set up yet. (<yellow>/hg setlobby</yellow>)";
        if (queue.containsKey(p.getUniqueId())) return "<red>You are already in the lobby.";
        queue.put(p.getUniqueId(), PlayerSnapshot.capture(p));
        p.getInventory().clear();
        items.give(p, mapVoting(), modeVoting());
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20.0 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setLevel(0);
        p.setExp(0f);
        plugin.lockMode(p, GameMode.ADVENTURE);
        p.setScoreboard(board);
        p.teleport(plugin.arenas().mainLobby);
        broadcast("<white>" + Msg.esc(p.getName()) + " <gray>joined the lobby <dark_gray>(<green>" + queue.size() + "<dark_gray>)");
        if (mapVoting() || modeVoting()) {
            Msg.send(p, "<gray>Use the items in your hotbar to <yellow>vote</yellow> for the map and the mode. The <red>bed</red> leaves the lobby.");
        }
        return null;
    }

    public void leave(Player p) {
        PlayerSnapshot s = queue.remove(p.getUniqueId());
        if (s == null) return;
        clearVotes(p.getUniqueId());
        p.closeInventory();
        s.restore(p, plugin);
        if (p.isOnline()) Msg.send(p, "<gray>You left the lobby.");
        refreshMenus();
    }

    public void forceStart() {
        forced = true;
        if (!counting) {
            counting = true;
            countdown = 3;
        } else {
            countdown = Math.min(countdown, 3);
        }
    }

    public void shutdown() {
        loop.cancel();
        for (Map.Entry<UUID, PlayerSnapshot> e : queue.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                p.closeInventory();
                e.getValue().restore(p, plugin);
            }
        }
        queue.clear();
        mapVotes.clear();
        modeVotes.clear();
    }

    private void broadcast(String mm) {
        for (UUID id : queue.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) Msg.send(p, mm);
        }
    }

    // ------------------------------------------------------------------ hotbar items + menus

    /** Right-click with a lobby item. */
    public void handleItemUse(Player p, ItemStack item) {
        String id = items.idOf(item);
        if (id == null) return;
        switch (id) {
            case LobbyItems.LEAVE -> leave(p);
            case LobbyItems.VOTE_MAP -> openMenu(p, VoteMenu.Kind.MAP);
            case LobbyItems.VOTE_MODE -> openMenu(p, VoteMenu.Kind.MODE);
            default -> { }
        }
    }

    private void openMenu(Player p, VoteMenu.Kind kind) {
        if (!queue.containsKey(p.getUniqueId())) return;
        VoteMenu holder = new VoteMenu(kind);
        Inventory inv;
        if (kind == VoteMenu.Kind.MAP) {
            if (!mapVoting()) return;
            List<Arena> ready = new ArrayList<>();
            for (Arena a : plugin.arenas().all()) if (a.ready() && a.world() != null) ready.add(a);
            int size = Math.max(9, Math.min(54, ((ready.size() + 1 + 8) / 9) * 9));
            inv = Bukkit.createInventory(holder, size, Msg.mm("<dark_gray>Vote for a map"));
            for (int i = 0; i < ready.size() && i < size - 1; i++) holder.slotKeys.put(i, ready.get(i).name.toLowerCase(Locale.ROOT));
            holder.slotKeys.put(size - 1, RANDOM);
        } else {
            if (!modeVoting()) return;
            inv = Bukkit.createInventory(holder, 9, Msg.mm("<dark_gray>Vote for a mode"));
            holder.slotKeys.put(2, "solo");
            holder.slotKeys.put(6, "teams");
        }
        holder.inventory = inv;
        populate(holder, p);
        p.openInventory(inv);
    }

    private ItemStack menuItem(Material m, String name, int votes, boolean chosen, boolean busy, String extra) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.mm(name).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.mm("<gray>Votes: <white>" + votes).decoration(TextDecoration.ITALIC, false));
        if (extra != null) lore.add(Msg.mm(extra).decoration(TextDecoration.ITALIC, false));
        lore.add(Msg.mm(busy ? "<red>Currently in use" : chosen ? "<green>✔ Your vote" : "<yellow>Click to vote")
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (chosen) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    private int mapCount(String key) {
        int n = 0;
        for (String v : mapVotes.values()) if (v.equals(key)) n++;
        return n;
    }

    private int modeCount(boolean teams) {
        int n = 0;
        for (boolean v : modeVotes.values()) if (v == teams) n++;
        return n;
    }

    private void populate(VoteMenu h, Player p) {
        UUID id = p.getUniqueId();
        if (h.kind == VoteMenu.Kind.MAP) {
            String mine = mapVotes.get(id);
            for (Map.Entry<Integer, String> e : h.slotKeys.entrySet()) {
                String key = e.getValue();
                ItemStack it;
                if (key.equals(RANDOM)) {
                    it = menuItem(Material.ENDER_EYE, "<light_purple><bold>Random Map", mapCount(RANDOM), key.equals(mine), false,
                            "<gray>A random free arena is chosen.");
                } else {
                    Arena a = plugin.arenas().get(key);
                    if (a == null) continue;
                    boolean busy = !isAvailable(a);
                    it = menuItem(busy ? Material.GRAY_DYE : Material.MAP, "<yellow><bold>" + Msg.esc(a.name),
                            mapCount(key), key.equals(mine), busy, null);
                }
                h.inventory.setItem(e.getKey(), it);
            }
        } else {
            Boolean mine = modeVotes.get(id);
            int size = Math.max(1, plugin.getConfig().getInt("game.team-size", 2));
            h.inventory.setItem(2, menuItem(Material.IRON_SWORD, "<yellow><bold>Solo", modeCount(false),
                    Boolean.FALSE.equals(mine), false, "<gray>Every tribute fights alone."));
            h.inventory.setItem(6, menuItem(Material.CYAN_BANNER, "<aqua><bold>Teams", modeCount(true),
                    Boolean.TRUE.equals(mine), false, "<gray>Teams of about " + size + ", split evenly."));
        }
    }

    private void refreshMenus() {
        for (UUID id : queue.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof VoteMenu h) populate(h, p);
        }
    }

    public void handleMenuClick(Player p, VoteMenu menu, int slot) {
        UUID id = p.getUniqueId();
        if (!queue.containsKey(id)) {
            p.closeInventory();
            return;
        }
        String key = menu.slotKeys.get(slot);
        if (key == null) return;
        if (menu.kind == VoteMenu.Kind.MAP) {
            String label = "Random Map";
            if (!key.equals(RANDOM)) {
                Arena a = plugin.arenas().get(key);
                if (a == null) return;
                if (!isAvailable(a)) {
                    Msg.send(p, "<red>That arena is currently in use.");
                    return;
                }
                label = a.name;
            }
            if (key.equals(mapVotes.get(id))) {
                Msg.send(p, "<gray>You already voted for that map.");
                return;
            }
            mapVotes.put(id, key);
            Msg.send(p, "<green>You voted for <white>" + Msg.esc(label) + "<green>.");
        } else {
            boolean teams = key.equals("teams");
            Boolean prev = modeVotes.get(id);
            if (prev != null && prev == teams) {
                Msg.send(p, "<gray>You already voted for that mode.");
                return;
            }
            modeVotes.put(id, teams);
            Msg.send(p, "<green>You voted for <white>" + (teams ? "Teams" : "Solo") + "<green>.");
        }
        Msg.sound(p, "entity.experience_orb.pickup", 0.8f, 1.2f);
        refreshMenus();
    }

    // ------------------------------------------------------------------ countdown

    private void tick() {
        try {
            queue.keySet().removeIf(id -> {
                if (Bukkit.getPlayer(id) != null) return false;
                plugin.unlockMode(id);
                clearVotes(id);
                return true;
            });
            int min = plugin.getConfig().getInt("game.min-players", 2);
            if (queue.isEmpty()) {
                counting = false;
                forced = false;
            } else if (!counting) {
                if (forced || queue.size() >= min) {
                    counting = true;
                    countdown = plugin.getConfig().getInt("game.lobby-countdown-seconds", 30);
                    broadcast("<green>Enough tributes have gathered! Cast your votes - the games start soon.");
                }
            } else if (!forced && queue.size() < min) {
                counting = false;
                broadcast("<red>Not enough tributes - countdown cancelled.");
            } else if (countdown <= 0) {
                if (tryStart(min)) {
                    counting = false;
                    forced = false;
                    noArenaWarned = false;
                } else {
                    for (UUID id : queue.keySet()) {
                        Player p = Bukkit.getPlayer(id);
                        if (p != null) p.sendActionBar(Msg.mm("<yellow>Waiting for a free arena..."));
                    }
                    if (!noArenaWarned) {
                        noArenaWarned = true;
                        broadcast("<yellow>All arenas are busy or not set up - you will be moved in as soon as one is free.");
                    }
                }
            } else {
                if (countdown <= 5 || countdown % 10 == 0) {
                    for (UUID id : queue.keySet()) {
                        Player p = Bukkit.getPlayer(id);
                        if (p == null) continue;
                        p.sendActionBar(Msg.mm("<yellow>Arena selection in <white>" + countdown + "s"));
                        Msg.sound(p, "block.note_block.hat", 1f, 1f);
                    }
                }
                countdown--;
            }
            updateSidebar();
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Lobby tick error", ex);
        }
    }

    // ------------------------------------------------------------------ choosing the arena and the mode

    private boolean isAvailable(Arena a) {
        World w = a.world();
        if (!a.ready() || w == null) return false;
        Game g = plugin.existingGame(a.name);
        if (g != null && !(g.state() == Game.State.WAITING && g.tributeCount() == 0)) return false;
        return !plugin.worldBusy(w);
    }

    private List<Arena> availableArenas() {
        List<Arena> out = new ArrayList<>();
        for (Arena a : plugin.arenas().all()) if (isAvailable(a)) out.add(a);
        return out;
    }

    private Arena randomArena(List<Arena> from, int players) {
        List<Arena> pool = new ArrayList<>(from);
        List<Arena> roomy = new ArrayList<>();
        for (Arena a : pool) if (a.spawns.size() >= players) roomy.add(a);
        if (!roomy.isEmpty()) pool = roomy;
        String last = plugin.lastArena();
        if (plugin.getConfig().getBoolean("arenas.avoid-repeat", true) && pool.size() > 1 && last != null)
            pool.removeIf(a -> a.name.equalsIgnoreCase(last));
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private MapResult tallyMap(List<Arena> available, int players) {
        if (!mapVoting()) return new MapResult(randomArena(available, players), 0, true, true, "");
        Map<String, Arena> byKey = new HashMap<>();
        for (Arena a : available) byKey.put(a.name.toLowerCase(Locale.ROOT), a);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String v : mapVotes.values()) {
            if (v.equals(RANDOM) || byKey.containsKey(v)) counts.merge(v, 1, Integer::sum);
        }
        if (counts.isEmpty()) return new MapResult(randomArena(available, players), 0, true, true, "");
        int best = Collections.max(counts.values());
        List<String> tied = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) if (e.getValue() == best) tied.add(e.getKey());
        String winner = tied.get(ThreadLocalRandom.current().nextInt(tied.size()));

        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : sorted) {
            if (sb.length() > 0) sb.append("<dark_gray> | ");
            String name = e.getKey().equals(RANDOM) ? "Random" : byKey.get(e.getKey()).name;
            sb.append("<white>").append(Msg.esc(name)).append("<gray>: <green>").append(e.getValue());
        }
        if (winner.equals(RANDOM)) return new MapResult(randomArena(available, players), best, true, false, sb.toString());
        return new MapResult(byKey.get(winner), best, false, false, sb.toString());
    }

    private ModeResult tallyMode(List<Player> players) {
        boolean defaultTeams = "TEAMS".equalsIgnoreCase(plugin.getConfig().getString("game.mode", "SOLO"));
        if (!modeVoting()) return new ModeResult(defaultTeams, 0, 0, true);
        int teams = 0, solo = 0;
        for (Player p : players) {
            Boolean v = modeVotes.get(p.getUniqueId());
            if (v == null) continue;
            if (v) teams++;
            else solo++;
        }
        if (teams == 0 && solo == 0) return new ModeResult(defaultTeams, 0, 0, true);
        boolean winTeams = teams == solo ? ThreadLocalRandom.current().nextBoolean() : teams > solo;
        return new ModeResult(winTeams, teams, solo, false);
    }

    private void announce(List<Player> players, MapResult mr, ModeResult mo) {
        for (Player p : players) {
            if (mapVoting()) {
                if (mr.noVotes()) {
                    Msg.send(p, "<gold>Map vote: <gray>no votes - a random arena was selected.");
                } else if (mr.random()) {
                    Msg.send(p, "<gold>Map vote: <white>Random Map <gray>won with <green>" + mr.votes() + "<gray> vote(s).");
                } else {
                    Msg.send(p, "<gold>Map vote: <white>" + Msg.esc(mr.arena().name) + " <gray>won with <green>" + mr.votes() + "<gray> vote(s).");
                }
                if (!mr.noVotes()) Msg.send(p, "<dark_gray>» " + mr.breakdown());
            }
            if (modeVoting()) {
                if (mo.noVotes()) {
                    Msg.send(p, "<aqua>Mode vote: <gray>no votes - playing <white>" + (mo.teams() ? "Teams" : "Solo") + " <gray>(server default).");
                } else {
                    int winVotes = mo.teams() ? mo.teamVotes() : mo.soloVotes();
                    Msg.send(p, "<aqua>Mode vote: <white>" + (mo.teams() ? "Teams" : "Solo") + " <gray>won with <green>" + winVotes
                            + "<gray> vote(s) <dark_gray>(<white>Solo: " + mo.soloVotes() + "<dark_gray> | <white>Teams: " + mo.teamVotes() + "<dark_gray>)");
                }
            }
        }
    }

    private boolean tryStart(int min) {
        List<Arena> available = availableArenas();
        if (available.isEmpty()) return false;
        MapResult mr = tallyMap(available, queue.size());
        Arena arena = mr.arena();
        List<Player> players = new ArrayList<>();
        for (UUID id : queue.keySet()) {
            if (players.size() >= arena.spawns.size()) break;
            Player p = Bukkit.getPlayer(id);
            if (p != null) players.add(p);
        }
        if (players.size() < (forced ? 1 : min)) return false;
        ModeResult mo = tallyMode(players);
        announce(players, mr, mo);
        Game g = plugin.gameFor(arena);
        for (Player p : players) {
            p.closeInventory();
            clearVotes(p.getUniqueId());
            g.adopt(p, queue.remove(p.getUniqueId()));
        }
        g.begin(mo.teams());
        refreshMenus();
        return true;
    }

    // ------------------------------------------------------------------ sidebar

    private void updateSidebar() {
        for (String s : entries) board.resetScores(s);
        entries.clear();
        int min = plugin.getConfig().getInt("game.min-players", 2);
        List<String> lines = new ArrayList<>();
        lines.add("<dark_gray>───────────────");
        lines.add("<gray>Players: <green>" + queue.size());
        lines.add(counting ? "<yellow>Arena in <white>" + Math.max(0, countdown) + "s"
                : "<yellow>Need <white>" + min + "<yellow> players");
        lines.add("<gray>Map: <white>vote or random");
        lines.add("<dark_gray>───────────────<reset>");
        int score = lines.size(), idx = 0;
        for (String line : lines) {
            String entry = LegacyComponentSerializer.legacySection().serialize(Msg.mm(line)) + "\u00a7" + Integer.toHexString(idx++);
            sidebar.getScore(entry).setScore(score--);
            entries.add(entry);
        }
    }
}
