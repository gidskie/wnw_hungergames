package com.hungergames;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.time.Duration;
import java.util.*;
import java.util.logging.Level;

/** One running Hunger Games match in one arena. Players arrive from the shared {@link Lobby}. */
public final class Game {

    public enum State { WAITING, LOBBY_COUNTDOWN, FREEZE, RUNNING, ENDING, RESETTING }
    public enum Weather { WINTER, SUNNY, THUNDERSTORM }
    public enum EventType { POISON_WATER, LOW_GRAVITY, BLOOD_MOON, SUPPLY_SURGE, ACID_RAIN, MUTT_HORDE, EXTREME_HUNGER }
    public enum Cause { PLAYER, BORDER, COLD, LIGHTNING, MUTT, POISON, ACID, ENVIRONMENT, LEFT }

    private static final NamedTextColor[] PALETTE = {
            NamedTextColor.RED, NamedTextColor.BLUE, NamedTextColor.GREEN, NamedTextColor.YELLOW,
            NamedTextColor.AQUA, NamedTextColor.LIGHT_PURPLE, NamedTextColor.GOLD, NamedTextColor.DARK_GREEN,
            NamedTextColor.DARK_AQUA, NamedTextColor.DARK_PURPLE, NamedTextColor.WHITE, NamedTextColor.GRAY
    };

    private record BlockKey(int x, int y, int z) {
        static BlockKey of(Block b) { return new BlockKey(b.getX(), b.getY(), b.getZ()); }
        static BlockKey of(Location l) { return new BlockKey(l.getBlockX(), l.getBlockY(), l.getBlockZ()); }
    }

    private record MuttInfo(UUID victim, String victimName, UUID killer, int killerTeam, ItemStack[] armor) {}

    private static final class Airdrop {
        Block beacon, glass, chest;
        boolean looted;
    }

    private final HungerGamesPlugin plugin;
    public final Arena arena;
    private final World world;
    private final Random rng = new Random();
    private final Scoreboard board;
    private final Objective sidebar;
    private final List<String> sidebarEntries = new ArrayList<>();
    private final BukkitTask loop;

    private State state = State.WAITING;
    private final Map<UUID, Tribute> tributes = new LinkedHashMap<>();
    private final Map<UUID, PlayerSnapshot> spectators = new HashMap<>();
    private final Set<UUID> deathCam = new HashSet<>();
    private final Map<BlockKey, BlockData> blockLog = new HashMap<>();
    private final Set<BlockKey> protectedBlocks = new HashSet<>();
    private final List<Airdrop> airdrops = new ArrayList<>();
    private final Map<UUID, MuttInfo> mutts = new HashMap<>();
    private final Set<UUID> hordeMobs = new HashSet<>();
    private UUID hordeTarget;

    private int countdown, elapsed, endTimer, startedWith;
    private boolean teamMode;
    private Weather weather = Weather.SUNNY;
    private EventType activeEvent;
    private int eventEndsAt, nextEventAt, nextAirdropAt, bountyNextAt;
    private double origBorderSize;
    private Location origBorderCenter;
    private boolean origStorm, origThunder;
    private long origTime, baseTime;
    private Difficulty origDifficulty;

    public Game(HungerGamesPlugin plugin, Arena arena) {
        this.plugin = plugin;
        this.arena = arena;
        this.world = arena.world();
        this.board = Bukkit.getScoreboardManager().getNewScoreboard();
        this.sidebar = board.registerNewObjective("hg", Criteria.DUMMY, Msg.mm("<yellow><bold>HUNGER GAMES"));
        this.sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        this.loop = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    // ------------------------------------------------------------------ accessors

    private FileConfiguration cfg() { return plugin.getConfig(); }
    public State state() { return state; }
    public World world() { return world; }
    public int tributeCount() { return tributes.size(); }
    public int maxPlayers() { return arena.spawns.size(); }
    public boolean isIdle() { return state == State.WAITING && tributes.isEmpty() && spectators.isEmpty(); }
    public boolean isBusy() { return isActiveMap() || state == State.RESETTING; }
    public boolean isActiveMap() { return state == State.FREEZE || state == State.RUNNING || state == State.ENDING; }
    public boolean isTribute(UUID id) { return tributes.containsKey(id); }
    public boolean isSpectator(UUID id) { return spectators.containsKey(id); }
    public boolean isAlive(UUID id) { Tribute t = tributes.get(id); return t != null && t.alive; }

    public int aliveCount() {
        int n = 0;
        for (Tribute t : tributes.values()) if (t.alive) n++;
        return n;
    }

    public boolean sameTeam(UUID a, UUID b) {
        Tribute x = tributes.get(a), y = tributes.get(b);
        return teamMode && x != null && y != null && x.team == y.team;
    }

    // ------------------------------------------------------------------ messaging helpers

    private List<Player> online() {
        List<Player> list = new ArrayList<>();
        for (Tribute t : tributes.values()) {
            if (t.left) continue;
            Player p = Bukkit.getPlayer(t.id);
            if (p != null) list.add(p);
        }
        for (UUID id : spectators.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    private void broadcast(String mm) {
        for (Player p : online()) Msg.send(p, mm);
    }

    private void soundAll(String key, float vol, float pitch) {
        for (Player p : online()) Msg.sound(p, key, vol, pitch);
    }

    private void showTitle(Player p, String main, String sub) {
        p.showTitle(Title.title(Msg.mm(main), Msg.mm(sub),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
    }

    private void titleAll(String main, String sub) {
        for (Player p : online()) showTitle(p, main, sub);
    }

    private static boolean valid(ItemStack it) {
        return it != null && it.getType() != Material.AIR;
    }

    private static ItemStack cl(ItemStack it) {
        return it == null ? null : it.clone();
    }

    private static double maxHealth(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? 20.0 : a.getValue();
    }

    private void heal(Player p) {
        p.setHealth(maxHealth(p));
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setLevel(0);
        p.setExp(0f);
        p.setFallDistance(0f);
        p.setGlowing(false);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
    }

    private static String fmtTime(int sec) {
        sec = Math.max(0, sec);
        return String.format("%d:%02d", sec / 60, sec % 60);
    }

    // ------------------------------------------------------------------ joining (from the lobby), leaving, spectating

    /** Moves a player from the shared lobby into this game (they are teleported when the match begins). */
    public void adopt(Player p, PlayerSnapshot snap) {
        Tribute t = new Tribute(p.getUniqueId(), p.getName());
        t.snapshot = snap;
        tributes.put(t.id, t);
        plugin.register(t.id, this);
    }

    /** @param teams the winning mode of the lobby vote (true = teams, false = solo) */
    public void begin(boolean teams) {
        beginFreeze(teams);
    }

    public String spectate(Player p) {
        if (tributes.containsKey(p.getUniqueId()) || spectators.containsKey(p.getUniqueId()))
            return "<red>You are already in this game.";
        if (arena.center == null) return "<red>This arena has no center set.";
        spectators.put(p.getUniqueId(), PlayerSnapshot.capture(p));
        plugin.register(p.getUniqueId(), this);
        p.getInventory().clear();
        plugin.lockMode(p, GameMode.SPECTATOR);
        p.setScoreboard(board);
        p.teleport(arena.spectate != null ? arena.spectate : arena.center.clone().add(0, 15, 0));
        return null;
    }

    public void leave(Player p) {
        UUID id = p.getUniqueId();
        Tribute t = tributes.get(id);
        if (t != null) {
            if (t.alive && (state == State.RUNNING || state == State.FREEZE)) {
                eliminate(p, recentKiller(t), Cause.LEFT, null);
            }
            deathCam.remove(id);
            Team tm = board.getEntryTeam(p.getName());
            if (tm != null) tm.removeEntry(p.getName());
            t.left = true;
            p.getInventory().clear();
            if (t.snapshot != null) t.snapshot.restore(p, plugin);
            t.snapshot = null;
        } else if (spectators.containsKey(id)) {
            PlayerSnapshot s = spectators.remove(id);
            if (s != null) s.restore(p, plugin);
        }
        plugin.unregister(id);
    }

    public void forceStop() {
        if (state == State.RUNNING) endGame(new ArrayList<>());
        else if (state == State.FREEZE) finish();
    }

    // ------------------------------------------------------------------ main loop

    private void tick() {
        try {
            switch (state) {
                case FREEZE -> tickFreeze();
                case RUNNING -> tickRunning();
                case ENDING -> tickEnding();
                default -> { }
            }
            if (state != State.WAITING) updateSidebar();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error ticking arena " + arena.name, ex);
        }
    }

    private void tickFreeze() {
        if (countdown <= 0) {
            startGame();
            return;
        }
        for (Player p : online()) {
            if (countdown <= 5) {
                p.showTitle(Title.title(Msg.mm("<yellow><bold>" + countdown), Msg.mm("<gray>Do not leave your plate!"),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
            } else {
                p.sendActionBar(Msg.mm("<yellow>The games begin in <white>" + countdown + "s"));
            }
            Msg.sound(p, "block.note_block.pling", 1f, countdown <= 3 ? 1.6f : 1f);
        }
        countdown--;
    }

    private void tickEnding() {
        endTimer--;
        if (endTimer <= 0) finish();
    }

    // ------------------------------------------------------------------ start sequence

    private void beginFreeze(boolean teams) {
        state = State.FREEZE;
        plugin.setLastArena(arena.name);
        countdown = cfg().getInt("game.freeze-countdown-seconds", 10);
        elapsed = 0;
        teamMode = teams;
        prepareWorld();
        assignTeams();
        startedWith = tributes.size();
        for (Tribute t : tributes.values()) {
            Player p = Bukkit.getPlayer(t.id);
            if (p == null) continue;
            heal(p);
            p.getInventory().clear();
            plugin.lockMode(p, GameMode.SURVIVAL);
            p.teleport(t.spawn);
            p.setScoreboard(board);
            if (hideTagsViaTab()) {
                TabHook.hide(p);
                UUID tid = t.id;
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    Player again = Bukkit.getPlayer(tid);
                    if (again != null && isTribute(tid)) TabHook.hide(again);
                }, 20L);
            }
            Msg.send(p, "<gray>Weather this game: " + weatherName() + (teamMode ? " <gray>| Team <white>" + (t.team + 1) : ""));
        }
        refillMapChests(false);
        refillCornucopia(false);
        for (Player p : online()) {
            p.showTitle(Title.title(Msg.mm("<gold><bold>" + Msg.esc(arena.name)), Msg.mm("<gray>The arena has been chosen"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2500), Duration.ofMillis(500))));
            Msg.sound(p, "entity.elder_guardian.curse", 0.6f, 1f);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state == State.FREEZE) {
                titleAll(weatherName(), weatherHint());
                soundAll("block.beacon.activate", 1f, 1f);
            }
        }, 70L);
    }

    private void prepareWorld() {
        WorldBorder wb = world.getWorldBorder();
        origBorderSize = wb.getSize();
        origBorderCenter = wb.getCenter();
        origStorm = world.hasStorm();
        origThunder = world.isThundering();
        origTime = world.getTime();
        origDifficulty = world.getDifficulty();
        if (origDifficulty == Difficulty.PEACEFUL && cfg().getBoolean("mutts.enabled", true)) world.setDifficulty(Difficulty.EASY);
        wb.setCenter(borderCenter());
        wb.setSize(initialBorder());
        wb.setDamageAmount(0);
        wb.setDamageBuffer(0);
        wb.setWarningDistance(5);
        weather = pickWeather();
        applyWeather();
        protectedBlocks.clear();
        for (Location l : arena.chests) protectedBlocks.add(BlockKey.of(l));
        for (Entity e : world.getEntities()) {
            if ((e instanceof Item || e instanceof ExperienceOrb) && arena.contains(e.getLocation(), radius())) e.remove();
        }
    }

    private double radius() {
        return initialBorder() / 2.0 + 32;
    }

    /** The border closes around the arena center (/hg arena setcenter). */
    private Location borderCenter() {
        return arena.center;
    }

    /** /hg arena setborder, else the largest square around the center that fits pos1/pos2, else the config default. */
    private double initialBorder() {
        if (arena.borderSize > 0) return arena.borderSize;
        if (arena.hasBounds() && arena.center != null) {
            double minX = Math.min(arena.pos1.getBlockX(), arena.pos2.getBlockX());
            double maxX = Math.max(arena.pos1.getBlockX(), arena.pos2.getBlockX()) + 1;
            double minZ = Math.min(arena.pos1.getBlockZ(), arena.pos2.getBlockZ());
            double maxZ = Math.max(arena.pos1.getBlockZ(), arena.pos2.getBlockZ()) + 1;
            double cx = arena.center.getX(), cz = arena.center.getZ();
            double half = Math.min(Math.min(cx - minX, maxX - cx), Math.min(cz - minZ, maxZ - cz));
            if (half >= 5) return Math.floor(half * 2);
        }
        return cfg().getDouble("border.initial-size", 140);
    }

    private double finalBorder() {
        double f = arena.borderFinal > 0 ? arena.borderFinal : cfg().getDouble("border.final-size", 20);
        return Math.min(f, initialBorder());
    }

    private Weather pickWeather() {
        String forcedW = cfg().getString("weather.force", "");
        if (forcedW != null && !forcedW.isBlank()) {
            try {
                return Weather.valueOf(forcedW.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
            }
        }
        int w = Math.max(0, cfg().getInt("weather.chances.winter", 1));
        int s = Math.max(0, cfg().getInt("weather.chances.sunny", 1));
        int t = Math.max(0, cfg().getInt("weather.chances.thunderstorm", 1));
        int total = w + s + t;
        if (total <= 0) return Weather.SUNNY;
        int roll = rng.nextInt(total);
        if (roll < w) return Weather.WINTER;
        if (roll < w + s) return Weather.SUNNY;
        return Weather.THUNDERSTORM;
    }

    private void applyWeather() {
        switch (weather) {
            case WINTER -> {
                world.setStorm(true);
                world.setThundering(false);
                world.setWeatherDuration(20 * 60 * 30);
                baseTime = 1000;
            }
            case THUNDERSTORM -> {
                world.setStorm(true);
                world.setThundering(true);
                world.setWeatherDuration(20 * 60 * 30);
                world.setThunderDuration(20 * 60 * 30);
                baseTime = 13000;
            }
            default -> {
                world.setStorm(false);
                world.setThundering(false);
                baseTime = 6000;
            }
        }
        world.setTime(baseTime);
    }

    private String weatherName() {
        return switch (weather) {
            case WINTER -> "<aqua><bold>❄ WINTER";
            case THUNDERSTORM -> "<yellow><bold>⚡ THUNDERSTORM";
            default -> "<gold><bold>☀ SUNNY DAY";
        };
    }

    private String weatherHint() {
        return switch (weather) {
            case WINTER -> "<gray>Stay under a roof or you will freeze!";
            case THUNDERSTORM -> "<gray>Lightning strikes those caught in the open!";
            default -> "<gray>A calm day... for now.";
        };
    }

    /**
     * Solo: every tribute is their own team. Teams: players are shuffled and dealt out round-robin, so team sizes
     * never differ by more than one (e.g. 7 players with team-size 2 -> 4 teams of 2/2/2/1). Teammates
     * then get neighbouring spawn plates.
     */
    private void assignTeams() {
        int size = Math.max(1, cfg().getInt("game.team-size", 2));
        List<Tribute> list = new ArrayList<>(tributes.values());
        Collections.shuffle(list, rng);
        int teamCount = teamMode ? Math.min(list.size(), Math.max(2, (int) Math.ceil(list.size() / (double) size))) : list.size();
        for (int i = 0; i < list.size(); i++) list.get(i).team = teamMode ? i % teamCount : i;
        list.sort(Comparator.comparingInt((Tribute t) -> t.team));
        for (Team tm : new ArrayList<>(board.getTeams())) tm.unregister();
        Map<Integer, Team> teams = new HashMap<>();
        for (int i = 0; i < list.size(); i++) {
            Tribute t = list.get(i);
            t.spawn = arena.spawns.get(i % arena.spawns.size());
            teams.computeIfAbsent(t.team, id -> newTeam(id)).addEntry(t.name);
        }
    }

    private Team newTeam(int id) {
        Team tm = board.registerNewTeam("hg" + id);
        tm.color(PALETTE[id % PALETTE.length]);
        applyTagRule(tm);
        tm.setAllowFriendlyFire(cfg().getBoolean("game.friendly-fire", false));
        tm.setCanSeeFriendlyInvisibles(true);
        return tm;
    }

    private boolean hideTagsViaTab() {
        return cfg().getBoolean("game.hide-tags-via-tab", true)
                && "HIDDEN".equalsIgnoreCase(cfg().getString("game.player-tags", "HIDDEN"));
    }

    private void applyTagRule(Team tm) {
        String mode = cfg().getString("game.player-tags", "HIDDEN").toUpperCase(Locale.ROOT);
        Team.OptionStatus st = switch (mode) {
            case "VISIBLE" -> Team.OptionStatus.ALWAYS;
            case "TEAMMATES" -> Team.OptionStatus.FOR_OWN_TEAM;
            default -> Team.OptionStatus.NEVER;
        };
        tm.setOption(Team.Option.NAME_TAG_VISIBILITY, st);
    }

    private void startGame() {
        state = State.RUNNING;
        elapsed = 0;
        nextAirdropAt = cfg().getInt("airdrop.first-after-seconds", 30);
        nextEventAt = cfg().getInt("events.first-after-seconds", 45);
        bountyNextAt = cfg().getInt("bounty.interval-seconds", 60);
        activeEvent = null;
        airdrops.clear();
        titleAll("<gold><bold>THE GAMES BEGIN", "<gray>May the odds be ever in your favor");
        soundAll("entity.ender_dragon.growl", 1f, 1f);
        int grace = cfg().getInt("game.grace-seconds", 15);
        if (grace > 0) broadcast("<yellow>PvP is disabled for <white>" + grace + "s<yellow>. Grab supplies from the Cornucopia!");
        Bukkit.getScheduler().runTask(plugin, this::checkWin);
    }

    // ------------------------------------------------------------------ running tick

    private void tickRunning() {
        FileConfiguration c = cfg();
        elapsed++;
        int duration = c.getInt("game.duration-seconds", 300);
        int grace = c.getInt("game.grace-seconds", 15);
        List<Tribute> snap = new ArrayList<>(tributes.values());
        for (Tribute t : snap) if (t.alive) t.survived++;

        if (grace > 0 && elapsed == grace) {
            broadcast("<red><bold>Grace period over - PvP is now enabled!");
            soundAll("entity.wither.spawn", 0.5f, 1.2f);
        }
        int shrinkStart = c.getInt("border.shrink-start-seconds", 60);
        if (elapsed == shrinkStart - 10 && shrinkStart > 10) broadcast("<yellow>The border will begin to close in <white>10 seconds<yellow>!");
        if (elapsed == shrinkStart) startShrink(duration);

        for (Tribute t : snap) {
            if (!t.alive) continue;
            Player p = Bukkit.getPlayer(t.id);
            if (p == null) continue;
            borderDamage(p, t);
            if (!t.alive) continue;
            weatherEffects(p, t);
            if (!t.alive) continue;
            eventEffects(p, t);
            if (!t.alive) continue;
            p.sendActionBar(Msg.mm("<gray>Kills: <white>" + t.kills + " <dark_gray>| <gray>Alive: <green>" + aliveCount()
                    + (bountyHolderIs(t) ? " <dark_gray>| <gold>★ BOUNTY" : "")));
        }

        for (int s : c.getIntegerList("refills.map-chests-at-seconds")) if (s == elapsed) refillMapChests(true);
        for (int s : c.getIntegerList("refills.cornucopia-at-seconds")) if (s == elapsed) refillCornucopia(true);

        if (c.getBoolean("airdrop.enabled", true) && elapsed >= nextAirdropAt && duration - elapsed > 5) {
            spawnAirdrop();
            nextAirdropAt = elapsed + Math.max(5, c.getInt("airdrop.interval-seconds", 30));
        }
        if (c.getBoolean("bounty.enabled", true) && elapsed >= bountyNextAt) {
            revealBounty();
            bountyNextAt = elapsed + Math.max(10, c.getInt("bounty.interval-seconds", 60));
        }
        handleEvents(duration);

        if (state != State.RUNNING) return;
        int left = duration - elapsed;
        if (left <= 0) {
            endTimeout();
            return;
        }
        if (left == 60 || left == 30 || left == 10) broadcast("<yellow>" + left + " seconds remaining!");
    }

    private void startShrink(int duration) {
        FileConfiguration c = cfg();
        double target = finalBorder();
        int endAt = duration - c.getInt("border.finish-before-end-seconds", 20);
        int secs = Math.max(10, endAt - elapsed);
        world.getWorldBorder().setSize(target, java.util.concurrent.TimeUnit.SECONDS, secs);
        titleAll("<red><bold>THE BORDER CLOSES", "<gray>Stay inside the safe zone!");
        soundAll("entity.elder_guardian.curse", 0.7f, 1f);
    }

    private void borderDamage(Player p, Tribute t) {
        WorldBorder wb = world.getWorldBorder();
        if (wb.isInside(p.getLocation())) return;
        FileConfiguration c = cfg();
        double initial = initialBorder();
        double fin = finalBorder();
        double progress = initial <= fin ? 1 : 1 - Math.max(0, Math.min(1, (wb.getSize() - fin) / (initial - fin)));
        double base = c.getDouble("border.damage-base", 1.0);
        double max = c.getDouble("border.damage-max", 6.0);
        double dmg = base + (max - base) * progress;
        p.sendActionBar(Msg.mm("<red><bold>⚠ OUTSIDE THE BORDER <white>-" + String.format("%.1f", dmg) + " HP/s"));
        drain(p, dmg, Cause.BORDER);
    }

    /** Armor-ignoring damage that still goes through our elimination flow. */
    private void drain(Player p, double amount, Cause cause) {
        double hp = p.getHealth();
        if (hp - amount <= 0) {
            eliminate(p, null, cause, null);
        } else {
            p.setHealth(hp - amount);
            p.playHurtAnimation(0f);
        }
    }

    // ------------------------------------------------------------------ weather

    private boolean sheltered(Player p) {
        Location eye = p.getEyeLocation();
        int top = world.getHighestBlockYAt(eye, HeightMap.MOTION_BLOCKING);
        return top > eye.getBlockY();
    }

    private void weatherEffects(Player p, Tribute t) {
        FileConfiguration c = cfg();
        if (weather == Weather.WINTER) {
            int slowAt = c.getInt("weather.winter.slowness-after-seconds", 30);
            int freezeAt = c.getInt("weather.winter.freeze-after-seconds", 60);
            if (!sheltered(p)) {
                t.cold++;
                p.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 6, 0.6, 0.8, 0.6, 0.01);
            } else {
                t.cold = Math.max(0, t.cold - c.getInt("weather.winter.shelter-recovery-per-second", 3));
            }
            if (t.cold == slowAt) Msg.send(p, "<aqua>❄ You are getting cold... find shelter under a roof!");
            if (t.cold == freezeAt) Msg.send(p, "<aqua><bold>❄ You are freezing to death! Get indoors!");
            if (t.cold >= slowAt) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 0, true, true, true));
            }
            if (t.cold >= freezeAt) {
                p.setFreezeTicks(p.getMaxFreezeTicks());
                int interval = Math.max(1, c.getInt("weather.winter.freeze-damage-interval-seconds", 2));
                if ((t.cold - freezeAt) % interval == 0) drain(p, c.getDouble("weather.winter.freeze-damage", 1.0), Cause.COLD);
            }
        } else if (weather == Weather.THUNDERSTORM) {
            if (t.strikeCooldown > 0) t.strikeCooldown--;
            if (t.strikeCooldown <= 0 && !sheltered(p)
                    && rng.nextDouble() < c.getDouble("weather.thunderstorm.strike-chance-per-second", 0.015)) {
                t.strikeCooldown = c.getInt("weather.thunderstorm.strike-cooldown-seconds", 20);
                strike(p);
            }
        }
    }

    private void strike(Player p) {
        FileConfiguration c = cfg();
        world.strikeLightningEffect(p.getLocation());
        damageArmor(p, c.getInt("weather.thunderstorm.armor-durability-loss-percent", 50));
        Msg.send(p, "<yellow>⚡ You were struck by lightning! Your armor is damaged.");
        drain(p, c.getDouble("weather.thunderstorm.damage", 3.0), Cause.LIGHTNING);
    }

    private void damageArmor(Player p, int percent) {
        ItemStack[] armor = p.getInventory().getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            ItemStack it = armor[i];
            if (!valid(it)) continue;
            int max = it.getType().getMaxDurability();
            if (max <= 0) continue;
            ItemMeta meta = it.getItemMeta();
            if (meta instanceof org.bukkit.inventory.meta.Damageable d) {
                int dmg = d.getDamage() + (int) Math.ceil(max * (percent / 100.0));
                if (dmg >= max) {
                    armor[i] = null;
                    Msg.sound(p, "entity.item.break", 1f, 1f);
                } else {
                    d.setDamage(dmg);
                    it.setItemMeta(meta);
                }
            }
        }
        p.getInventory().setArmorContents(armor);
    }

    // ------------------------------------------------------------------ random events

    private void handleEvents(int duration) {
        FileConfiguration c = cfg();
        if (!c.getBoolean("events.enabled", true)) return;
        if (activeEvent != null) {
            if (elapsed >= eventEndsAt) endEvent();
            else if (activeEvent == EventType.MUTT_HORDE) maintainHorde();
            return;
        }
        if (elapsed < nextEventAt || duration - elapsed < 25) return;
        List<EventType> pool = new ArrayList<>();
        for (String n : c.getStringList("events.enabled-events")) {
            try {
                pool.add(EventType.valueOf(n.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (pool.isEmpty()) return;
        nextEventAt = elapsed + Math.max(10, c.getInt("events.interval-seconds", 60));
        startEvent(pool.get(rng.nextInt(pool.size())));
    }

    private int eventDuration(EventType ev) {
        return cfg().getInt("events.durations." + ev.name(), cfg().getInt("events.duration-seconds", 40));
    }

    /** title, subtitle, chat description, tip */
    private String[] eventInfo(EventType ev) {
        return switch (ev) {
            case POISON_WATER -> new String[]{"<dark_green><bold>☠ POISONED WATERS", "Every body of water is deadly",
                    "All lakes, rivers and oceans are poisonous - standing in water hurts every second.",
                    "Stay on dry land and build a bridge instead of swimming."};
            case LOW_GRAVITY -> new String[]{"<aqua><bold>☁ LOW GRAVITY", "Jump higher, fall slower",
                    "Gravity is weakened - you jump much higher and take far less fall damage.",
                    "Use the height to escape fights or reach rooftops, but you are an easy target for bows."};
            case BLOOD_MOON -> new String[]{"<dark_red><bold>☾ BLOOD MOON", "Night falls and the Mutts grow stronger",
                    "It is night and every Mutt now has Strength and Speed.",
                    "Avoid fighting near fallen tributes - their Mutts are deadlier than ever."};
            case SUPPLY_SURGE -> new String[]{"<green><bold>✦ SUPPLY SURGE", "All chests refilled + a bonus airdrop",
                    "Every chest in the arena has been refilled and an extra airdrop has landed.",
                    "Follow the beacon beam and loot fresh chests before the others do."};
            case ACID_RAIN -> new String[]{"<dark_green><bold>☣ ACID RAIN", "Armor corrodes in the open",
                    "Acid rain is falling! Your armor loses durability every second - with no armor you lose health instead.",
                    "Take cover under a roof or trees - the rain only hurts under the open sky."};
            case MUTT_HORDE -> new String[]{"<red><bold>☠ MUTT HORDE", "A horde hunts one tribute",
                    "A horde of mutts is unleashed on a random tribute. They vanish when the event ends.",
                    "If you are hunted, fight at a choke point. Mutts drop coal, iron, gold and rarely diamonds."};
            case EXTREME_HUNGER -> new String[]{"<gold><bold>⚠ EXTREME HUNGER", "Your hunger bar drains fast",
                    "Hunger drains much faster than normal.",
                    "Eat now and keep food on you - starving will hurt."};
        };
    }

    private void startEvent(EventType ev) {
        int dur = eventDuration(ev);
        String[] info = eventInfo(ev);
        boolean instant = ev == EventType.SUPPLY_SURGE;
        titleAll(info[0], "<gray>" + info[1] + (instant ? "" : " <dark_gray>(" + dur + "s)"));
        broadcast("<gold><bold>EVENT <dark_gray>» " + info[0]);
        broadcast("<gray>" + info[2]);
        broadcast("<yellow>Tip: <white>" + info[3]);
        if (instant) {
            refillMapChests(false);
            spawnAirdrop();
            soundAll("entity.player.levelup", 1f, 0.8f);
            return;
        }
        activeEvent = ev;
        eventEndsAt = elapsed + dur;
        switch (ev) {
            case BLOOD_MOON -> {
                world.setTime(18000);
                for (UUID id : mutts.keySet()) {
                    Entity e = Bukkit.getEntity(id);
                    if (e instanceof Zombie z) buffMutt(z);
                }
            }
            case ACID_RAIN -> world.setStorm(true);
            case MUTT_HORDE -> startHorde(dur);
            default -> { }
        }
        soundAll("entity.wither.ambient", 1f, 0.7f);
    }

    private void endEvent() {
        if (activeEvent == EventType.BLOOD_MOON) world.setTime(baseTime);
        if (activeEvent == EventType.ACID_RAIN) world.setStorm(weather != Weather.SUNNY);
        if (activeEvent == EventType.MUTT_HORDE) clearHorde();
        broadcast("<gray>The event has ended.");
        activeEvent = null;
    }

    // ---- Mutt Horde event

    private Player randomAlivePlayer() {
        List<Player> alive = new ArrayList<>();
        for (Tribute t : tributes.values()) {
            Player p = t.alive && !t.left ? Bukkit.getPlayer(t.id) : null;
            if (p != null) alive.add(p);
        }
        return alive.isEmpty() ? null : alive.get(rng.nextInt(alive.size()));
    }

    /**
     * Finds a place a mob can really stand: solid ground, two free blocks above, not in a liquid.
     * Scans outward from the given height (instead of trusting the world's height map, which is wrong
     * for caves, roofed maps and pasted/edited maps) so mobs never end up inside the terrain.
     */
    private Location standableNear(int x, int z, int aroundY) {
        int top = world.getMaxHeight() - 2;
        int bottom = world.getMinHeight() + 1;
        for (int d = 0; d <= 12; d++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                if (d == 0 && sign == -1) continue;
                int y = aroundY + d * sign;
                if (y > top || y < bottom) continue;
                Block ground = world.getBlockAt(x, y - 1, z);
                Block feet = world.getBlockAt(x, y, z);
                Block head = world.getBlockAt(x, y + 1, z);
                if (ground.getType().isSolid() && !ground.isLiquid()
                        && feet.isPassable() && !feet.isLiquid()
                        && head.isPassable() && !head.isLiquid()) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
            }
        }
        return null;
    }

    /** A safe spot at or right next to the given location (falls back to the location itself). */
    private Location safeSpawn(Location around) {
        int[][] offsets = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, -1}};
        for (int[] o : offsets) {
            Location l = standableNear(around.getBlockX() + o[0], around.getBlockZ() + o[1], around.getBlockY());
            if (l != null) return l;
        }
        return around.clone();
    }

    private Location hordeSpawnSpot(Location around, double dist) {
        WorldBorder wb = world.getWorldBorder();
        for (int i = 0; i < 16; i++) {
            double ang = rng.nextDouble() * Math.PI * 2;
            double d = dist + rng.nextDouble() * 4;
            int x = (int) Math.floor(around.getX() + Math.cos(ang) * d);
            int z = (int) Math.floor(around.getZ() + Math.sin(ang) * d);
            Location l = standableNear(x, z, around.getBlockY());
            if (l == null || !wb.isInside(l)) continue;
            return l;
        }
        return safeSpawn(around);
    }

    private void startHorde(int dur) {
        FileConfiguration c = cfg();
        Player target = randomAlivePlayer();
        if (target == null) return;
        hordeTarget = target.getUniqueId();
        List<EntityType> types = new ArrayList<>();
        for (String n : c.getStringList("events.mutt-horde.mobs")) {
            try {
                types.add(EntityType.valueOf(n.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (types.isEmpty()) types = List.of(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER);
        int count = Math.max(1, c.getInt("events.mutt-horde.count", 6));
        double dist = c.getDouble("events.mutt-horde.spawn-distance", 14);
        plugin.muttSpawning = true;
        try {
            for (int i = 0; i < count; i++) {
                EntityType et = types.get(rng.nextInt(types.size()));
                Entity e = world.spawnEntity(hordeSpawnSpot(target.getLocation(), dist), et);
                if (!(e instanceof Mob m)) {
                    e.remove();
                    continue;
                }
                if (m instanceof Zombie z) z.setBaby(false);
                m.setRemoveWhenFarAway(false);
                m.setCanPickupItems(false);
                m.customName(Msg.mm("<dark_red>☠ <red>Mutt"));
                m.setCustomNameVisible(true);
                m.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, (dur + 10) * 20, 0, true, false, false));
                m.setTarget(target);
                hordeMobs.add(m.getUniqueId());
            }
        } finally {
            plugin.muttSpawning = false;
        }
        if (hordeMobs.isEmpty()) {
            plugin.getLogger().warning("The Mutt Horde could not spawn in world '" + world.getName()
                    + "'. Check that monsters are allowed there and the difficulty is not Peaceful.");
        }
        String name = Msg.esc(target.getName());
        titleAll("<red><bold>☠ MUTT HORDE", "<white>" + name + " <gray>is being hunted!");
        broadcast("<red><bold>☠ The Mutt Horde is hunting <white>" + name + "<red><bold>!");
        Msg.send(target, "<red><bold>The horde is coming for YOU! <gray>Fight them off - or run!");
        Msg.sound(target, "entity.wither.spawn", 0.7f, 1.2f);
    }

    private void maintainHorde() {
        Tribute tt = hordeTarget == null ? null : tributes.get(hordeTarget);
        Player target = tt != null && tt.alive ? Bukkit.getPlayer(hordeTarget) : null;
        if (target == null) {
            target = randomAlivePlayer();
            if (target == null) {
                clearHorde();
                return;
            }
            hordeTarget = target.getUniqueId();
            broadcast("<red>☠ The Mutt Horde has a new prey: <white>" + Msg.esc(target.getName()) + "<red>!");
            Msg.send(target, "<red><bold>The horde is now hunting YOU!");
        }
        for (UUID id : new ArrayList<>(hordeMobs)) {
            Entity e = Bukkit.getEntity(id);
            if (!(e instanceof Mob m) || !m.isValid()) {
                hordeMobs.remove(id);
                continue;
            }
            if (m.getTarget() != target) m.setTarget(target);
        }
    }

    private void clearHorde() {
        for (UUID id : new ArrayList<>(hordeMobs)) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        hordeMobs.clear();
        hordeTarget = null;
    }

    public boolean isHordeMob(Entity e) {
        return hordeMobs.contains(e.getUniqueId());
    }

    public boolean hordeMayTarget(Entity target) {
        return target instanceof Player p && p.getUniqueId().equals(hordeTarget);
    }

    public void handleHordeDeath(EntityDeathEvent e) {
        hordeMobs.remove(e.getEntity().getUniqueId());
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.getDrops().addAll(plugin.loot().hordeDrops.roll(rng));
    }

    private void buffMutt(Zombie z) {
        int ticks = Math.max(40, (eventEndsAt - elapsed) * 20);
        z.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, ticks, 0));
        z.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, 1));
    }

    private void eventEffects(Player p, Tribute t) {
        if (activeEvent == null) return;
        FileConfiguration c = cfg();
        switch (activeEvent) {
            case POISON_WATER -> {
                if (p.isInWater()) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 1));
                    Msg.sound(p, "entity.player.hurt_drown", 0.6f, 1f);
                    drain(p, c.getDouble("events.poison-water-damage", 1.0), Cause.POISON);
                }
            }
            case LOW_GRAVITY -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 40, 2, true, false, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 40, 0, true, false, false));
            }
            case ACID_RAIN -> {
                if (c.getBoolean("events.acid-rain.only-outdoors", true) && sheltered(p)) return;
                Msg.sound(p, "block.lava.extinguish", 0.4f, 1.4f);
                if (!damageArmorPoints(p, c.getInt("events.acid-rain.armor-durability-per-second", 5))) {
                    drain(p, c.getDouble("events.acid-rain.heart-damage", 0.5), Cause.ACID);
                }
            }
            case EXTREME_HUNGER -> {
                int rate = Math.max(1, c.getInt("events.extreme-hunger.food-per-second", 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 40,
                        c.getInt("events.extreme-hunger.hunger-effect-level", 2), true, false, false));
                float sat = p.getSaturation();
                if (sat > 0f) p.setSaturation(Math.max(0f, sat - 2f * rate));
                else p.setFoodLevel(Math.max(0, p.getFoodLevel() - rate));
            }
            default -> { }
        }
    }

    /** Removes durability from every armor piece. @return false if the player wears no (damageable) armor. */
    private boolean damageArmorPoints(Player p, int points) {
        ItemStack[] armor = p.getInventory().getArmorContents();
        boolean any = false;
        for (int i = 0; i < armor.length; i++) {
            ItemStack it = armor[i];
            if (!valid(it)) continue;
            int max = it.getType().getMaxDurability();
            if (max <= 0) continue;
            ItemMeta meta = it.getItemMeta();
            if (meta instanceof org.bukkit.inventory.meta.Damageable d) {
                any = true;
                int dmg = d.getDamage() + Math.max(0, points);
                if (dmg >= max) {
                    armor[i] = null;
                    Msg.sound(p, "entity.item.break", 1f, 1f);
                } else {
                    d.setDamage(dmg);
                    it.setItemMeta(meta);
                }
            }
        }
        if (any) p.getInventory().setArmorContents(armor);
        return any;
    }

    // ------------------------------------------------------------------ chests / airdrops

    private boolean isCornucopia(Location l) {
        double r = cfg().getDouble("cornucopia.radius", 12);
        double dx = l.getX() - arena.center.getX();
        double dz = l.getZ() - arena.center.getZ();
        return dx * dx + dz * dz <= r * r;
    }

    private void fillAt(Location l, List<ItemStack> items) {
        BlockState st = world.getBlockAt(l).getState();
        Inventory inv = null;
        if (st instanceof Chest ch) inv = ch.getBlockInventory();
        else if (st instanceof Container co) inv = co.getInventory();
        if (inv != null) Loot.fill(inv, items, rng);
    }

    private void refillMapChests(boolean announce) {
        for (Location l : arena.chests) {
            if (!isCornucopia(l)) fillAt(l, plugin.loot().map.roll(rng));
        }
        if (announce) {
            broadcast("<green>✦ The chests across the arena have been refilled!");
            soundAll("block.chest.open", 1f, 1f);
        }
    }

    private void refillCornucopia(boolean announce) {
        int alive = aliveCount();
        for (Location l : arena.chests) {
            if (isCornucopia(l)) fillAt(l, plugin.loot().cornucopia(rng, alive, startedWith));
        }
        if (announce) {
            int tier = plugin.loot().tierFor(alive, startedWith);
            titleAll("<gold><bold>✦ CORNUCOPIA REFILLED", tier > 0
                    ? "<red>High risk, high reward <gray>- only " + alive + "/" + startedWith + " tributes remain"
                    : "<gray>Fresh supplies at the center");
            soundAll("block.end_portal_frame.fill", 1f, 0.8f);
        }
    }

    private Block findAirdropSpot() {
        WorldBorder wb = world.getWorldBorder();
        double half = wb.getSize() / 2.0 * 0.8;
        Location c = wb.getCenter();
        for (int i = 0; i < 30; i++) {
            int x = (int) Math.floor(c.getX() + (rng.nextDouble() * 2 - 1) * half);
            int z = (int) Math.floor(c.getZ() + (rng.nextDouble() * 2 - 1) * half);
            int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING);
            int yNoLeaves = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (y != yNoLeaves) continue;
            Block top = world.getBlockAt(x, y, z);
            if (top.isLiquid() || top.getType() == Material.AIR) continue;
            if (!arena.contains(top.getLocation(), radius())) continue;
            if (top.getY() + 5 >= world.getMaxHeight()) continue;
            return top;
        }
        return null;
    }

    private void setLogged(Block b, Material m) {
        blockLog.putIfAbsent(BlockKey.of(b), b.getBlockData());
        protectedBlocks.add(BlockKey.of(b));
        b.setType(m, false);
    }

    private void spawnAirdrop() {
        Block spot = findAirdropSpot();
        if (spot == null) return;
        int x = spot.getX(), y = spot.getY() + 1, z = spot.getZ();
        Airdrop a = new Airdrop();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                setLogged(world.getBlockAt(x + dx, y, z + dz), Material.IRON_BLOCK);
        a.beacon = world.getBlockAt(x, y + 1, z);
        setLogged(a.beacon, Material.BEACON);
        Material glass = Material.matchMaterial(cfg().getString("airdrop.glass", "RED_STAINED_GLASS"));
        a.glass = world.getBlockAt(x, y + 2, z);
        setLogged(a.glass, glass == null ? Material.RED_STAINED_GLASS : glass);
        a.chest = world.getBlockAt(x + 1, y + 1, z);
        setLogged(a.chest, Material.CHEST);
        fillAt(a.chest.getLocation(), plugin.loot().airdrop.roll(rng));
        airdrops.add(a);

        String key = cfg().getString("airdrop.sound", "block.end_portal.spawn");
        for (Player p : online()) {
            Msg.sound(p, key, 1f, 1f);
            showTitle(p, "<gold><bold>✦ AIRDROP INCOMING", "<gray>Follow the beacon ray!");
            Msg.send(p, "<gold>Airdrop landed at <white>X: " + x + " Z: " + z + " <gray>(" + direction(p.getLocation(), x, z) + ")");
        }
    }

    private static String direction(Location from, int x, int z) {
        double dx = x - from.getX(), dz = z - from.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        String ns = Math.abs(dz) > Math.abs(dx) * 0.4 ? (dz < 0 ? "N" : "S") : "";
        String ew = Math.abs(dx) > Math.abs(dz) * 0.4 ? (dx < 0 ? "W" : "E") : "";
        return (int) dist + "m " + ns + ew;
    }

    /** Called by the listener whenever someone touches an inventory; removes the beam once an airdrop is emptied. */
    public void checkAirdrop(Inventory inv) {
        Location l = inv.getLocation();
        if (l == null || airdrops.isEmpty()) return;
        for (Airdrop a : airdrops) {
            if (a.looted || a.chest.getX() != l.getBlockX() || a.chest.getY() != l.getBlockY() || a.chest.getZ() != l.getBlockZ()) continue;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (a.looted || !inv.isEmpty()) return;
                a.looted = true;
                protectedBlocks.remove(BlockKey.of(a.beacon));
                a.beacon.setType(Material.AIR, false);
                a.glass.setType(Material.AIR, false);
                broadcast("<gray>An airdrop has been looted - its beacon fades.");
            });
        }
    }

    // ------------------------------------------------------------------ bounty hunter

    private Tribute leader() {
        int min = cfg().getInt("bounty.min-kills", 1);
        Tribute best = null;
        for (Tribute t : tributes.values()) {
            if (!t.alive || t.kills < min) continue;
            if (best == null || t.kills > best.kills) best = t;
        }
        return best;
    }

    private boolean bountyHolderIs(Tribute t) {
        return cfg().getBoolean("bounty.enabled", true) && leader() == t;
    }

    private void revealBounty() {
        Tribute l = leader();
        if (l == null) return;
        Player p = Bukkit.getPlayer(l.id);
        if (p == null) return;
        int secs = cfg().getInt("bounty.glow-seconds", 10);
        p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, secs * 20, 0, false, false, false));
        broadcast("<gold><bold>★ BOUNTY ★ <white>" + Msg.esc(l.name) + " <gray>leads with <red>" + l.kills
                + " kills <gray>and is revealed for <white>" + secs + "s<gray>! Kill them for Speed + Regeneration.");
        for (Player o : online()) Msg.sound(o, "block.note_block.bell", 1f, 0.8f);
        Msg.send(p, "<red>You carry the bounty! Everyone can see you.");
    }

    private void bountyReward(Player killer) {
        int sp = cfg().getInt("bounty.reward-speed-seconds", 20);
        int rg = cfg().getInt("bounty.reward-regeneration-seconds", 10);
        killer.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, sp * 20, 0));
        killer.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, rg * 20, 0));
        Msg.send(killer, "<gold>★ Bounty claimed! <gray>Speed I and Regeneration I granted.");
        Msg.sound(killer, "entity.player.levelup", 1f, 1.2f);
    }

    // ------------------------------------------------------------------ damage / death handling

    private static boolean hasTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private Player recentKiller(Tribute t) {
        if (t.lastAttacker == null || System.currentTimeMillis() - t.lastAttackAt > 15000) return null;
        Tribute kt = tributes.get(t.lastAttacker);
        Player kp = Bukkit.getPlayer(t.lastAttacker);
        return kt != null && kt.alive && kp != null ? kp : null;
    }

    private static String envText(EntityDamageEvent.DamageCause dc) {
        return switch (dc) {
            case FALL -> "hit the ground too hard";
            case DROWNING -> "drowned";
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> "burned to death";
            case BLOCK_EXPLOSION, ENTITY_EXPLOSION -> "blew up";
            case VOID -> "fell into the void";
            case STARVATION -> "starved";
            case SUFFOCATION -> "suffocated";
            case MAGIC, POISON -> "was killed by magic";
            default -> "died";
        };
    }

    public void handleDamage(EntityDamageEvent e, Player p) {
        Tribute t = tributes.get(p.getUniqueId());
        if (t == null || !t.alive || state != State.RUNNING) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent be && !trackAttack(be, p, t)) {
            e.setCancelled(true);
            return;
        }
        double after = p.getHealth() - e.getFinalDamage();
        if (after > 0 || hasTotem(p)) return;
        e.setCancelled(true);
        Player killer = recentKiller(t);
        Cause cause;
        String detail = null;
        if (killer != null) {
            cause = Cause.PLAYER;
        } else if (t.lastMuttOf != null && System.currentTimeMillis() - t.lastAttackAt < 10000) {
            cause = Cause.MUTT;
            detail = t.lastMuttOf;
        } else {
            cause = Cause.ENVIRONMENT;
            detail = envText(e.getCause());
        }
        eliminate(p, killer, cause, detail);
    }

    /** @return false if the hit must be cancelled. */
    private boolean trackAttack(EntityDamageByEntityEvent be, Player victim, Tribute vt) {
        Entity d = be.getDamager();
        Player atk = null;
        if (d instanceof Player pl) atk = pl;
        else if (d instanceof Projectile pr && pr.getShooter() instanceof Player sp) atk = sp;
        long now = System.currentTimeMillis();
        if (atk != null) {
            if (atk.getUniqueId().equals(victim.getUniqueId())) return true;
            Tribute at = tributes.get(atk.getUniqueId());
            if (at == null || !at.alive) return false;
            if (elapsed < cfg().getInt("game.grace-seconds", 15)) return false;
            if (teamMode && at.team == vt.team && !cfg().getBoolean("game.friendly-fire", false)) return false;
            vt.lastAttacker = atk.getUniqueId();
            vt.lastAttackAt = now;
            vt.lastWeapon = cl(atk.getInventory().getItemInMainHand());
            vt.lastMuttOf = null;
            return true;
        }
        MuttInfo mi = mutts.get(d.getUniqueId());
        if (mi != null) {
            vt.lastMuttOf = mi.victimName();
            vt.lastAttackAt = now;
            vt.lastAttacker = null;
        }
        return true;
    }

    private static String weaponName(ItemStack it) {
        if (!valid(it)) return "their fists";
        return it.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private String deathText(Player victim, Player killer, Cause cause, String detail, Tribute t) {
        String n = "<white>" + Msg.esc(victim.getName()) + "<red>";
        return switch (cause) {
            case PLAYER -> n + " was slain by <white>" + Msg.esc(killer == null ? "someone" : killer.getName())
                    + "<red> using <white>" + weaponName(t.lastWeapon);
            case BORDER -> n + " was caught outside the border";
            case COLD -> n + " froze to death";
            case LIGHTNING -> n + " was struck down by lightning";
            case POISON -> n + " succumbed to the poisoned waters";
            case ACID -> n + " was dissolved by the acid rain";
            case MUTT -> n + " was mauled by <white>" + Msg.esc(detail == null ? "a" : detail) + "<red>'s Mutt";
            case LEFT -> n + " left the arena";
            default -> n + " " + (detail == null ? "died" : detail);
        };
    }

    private Location safeSpectLoc(Location l) {
        if (l == null || l.getY() < world.getMinHeight() + 2) return arena.center.clone().add(0, 15, 0);
        return l.clone().add(0, 2, 0);
    }

    /** The single path through which every tribute leaves the game (kills, border, weather, quitting...). */
    public void eliminate(Player victim, Player killer, Cause cause, String detail) {
        Tribute t = tributes.get(victim.getUniqueId());
        if (t == null || !t.alive) return;
        FileConfiguration c = cfg();
        t.alive = false;
        Location loc = victim.getLocation().clone();
        t.deathLoc = loc;
        boolean dead = victim.isDead();
        boolean muttOn = c.getBoolean("mutts.enabled", true) && cause != Cause.LEFT && state == State.RUNNING;

        // Items: dropped for others to loot. Armor goes to the Mutt if enabled.
        PlayerInventory inv = victim.getInventory();
        ItemStack[] armor = new ItemStack[4];
        ItemStack[] ac = inv.getArmorContents();
        for (int i = 0; i < 4 && i < ac.length; i++) armor[i] = cl(ac[i]);
        List<ItemStack> drops = new ArrayList<>();
        for (ItemStack it : inv.getStorageContents()) if (valid(it)) drops.add(it.clone());
        if (valid(inv.getItemInOffHand())) drops.add(inv.getItemInOffHand().clone());
        if (!muttOn) for (ItemStack it : armor) if (valid(it)) drops.add(it.clone());
        Location dropAt = loc.getY() < world.getMinHeight() + 2 ? arena.center.clone().add(0, 3, 0) : loc;
        for (ItemStack it : drops) world.dropItemNaturally(dropAt, it);
        inv.clear();

        // Kill credit + bounty
        Tribute leader = leader();
        boolean bountyKill = leader == t;
        Tribute kt = null;
        if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
            kt = tributes.get(killer.getUniqueId());
            if (kt != null && kt.alive) {
                kt.kills++;
                killer.sendActionBar(Msg.mm("<red>☠ You eliminated <white>" + Msg.esc(victim.getName()) + " <gray>(" + kt.kills + " kills)"));
                Msg.sound(killer, "entity.experience_orb.pickup", 1f, 0.8f);
                if (bountyKill) bountyReward(killer);
            } else {
                kt = null;
            }
        }

        // Announcement + cannon
        int left = aliveCount();
        broadcast("<red>☠ " + deathText(victim, kt == null ? null : killer, cause, detail, t)
                + " <dark_gray>(<green>" + left + "<gray> remain<dark_gray>)");
        if (cause != Cause.LEFT) soundAll("entity.generic.explode", 0.7f, 0.6f);

        if (cause == Cause.LEFT) {
            Bukkit.getScheduler().runTask(plugin, this::checkWin);
            return;
        }
        if (muttOn) spawnMutt(victim, kt == null ? null : killer, kt == null ? -1 : kt.team, armor, loc);
        if (!dead) deathCam(victim, kt == null ? null : killer, loc, t, cause, detail);
        Bukkit.getScheduler().runTask(plugin, this::checkWin);
    }

    /** Fallback for deaths we could not intercept (e.g. /kill, totem edge cases). */
    public void handleVanillaDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Tribute t = tributes.get(p.getUniqueId());
        e.deathMessage(null);
        e.setDroppedExp(0);
        e.getDrops().clear();
        if (t == null || !t.alive || state != State.RUNNING) return;
        Player killer = recentKiller(t);
        eliminate(p, killer, killer != null ? Cause.PLAYER : Cause.ENVIRONMENT, "died");
    }

    public void handleRespawn(PlayerRespawnEvent e) {
        Tribute t = tributes.get(e.getPlayer().getUniqueId());
        if (t == null || t.alive) return;
        e.setRespawnLocation(safeSpectLoc(t.deathLoc));
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            plugin.lockMode(p, GameMode.SPECTATOR);
            p.setScoreboard(board);
        });
    }

    // ------------------------------------------------------------------ mutts (fallen tributes)

    private void spawnMutt(Player victim, Player killer, int killerTeam, ItemStack[] armor, Location loc) {
        FileConfiguration c = cfg();
        MuttInfo info = new MuttInfo(victim.getUniqueId(), victim.getName(),
                killer == null ? null : killer.getUniqueId(), killerTeam, armor);
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(victim);
            head.setItemMeta(sm);
        }
        Location spawnAt = safeSpawn(loc.getY() < world.getMinHeight() + 2 ? arena.center.clone().add(0, 3, 0) : loc);
        double hp = c.getDouble("mutts.health", 40.0);
        plugin.muttSpawning = true;
        final Zombie z;
        try {
            z = world.spawn(spawnAt, Zombie.class, zz -> {
                zz.setBaby(false);
                zz.setRemoveWhenFarAway(false);
                zz.setCanPickupItems(false);
                zz.setShouldBurnInDay(false);
                zz.customName(Msg.mm("<dark_red>☠ <red>" + Msg.esc(victim.getName()) + "'s Mutt"));
                zz.setCustomNameVisible(true);
                setBase(zz, Attribute.MAX_HEALTH, hp);
                setBase(zz, Attribute.ATTACK_DAMAGE, c.getDouble("mutts.damage", 6.0));
                setBase(zz, Attribute.MOVEMENT_SPEED, c.getDouble("mutts.speed", 0.28));
                setBase(zz, Attribute.FOLLOW_RANGE, 64.0);
                zz.setHealth(hp);
                EntityEquipment eq = zz.getEquipment();
                if (eq != null) {
                    eq.setHelmet(head);
                    eq.setChestplate(armor.length > 2 ? cl(armor[2]) : null);
                    eq.setLeggings(armor.length > 1 ? cl(armor[1]) : null);
                    eq.setBoots(armor.length > 0 ? cl(armor[0]) : null);
                    eq.setHelmetDropChance(0f);
                    eq.setChestplateDropChance(0f);
                    eq.setLeggingsDropChance(0f);
                    eq.setBootsDropChance(0f);
                    eq.setItemInMainHandDropChance(0f);
                }
            });
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not spawn a Mutt in arena " + arena.name, ex);
            return;
        } finally {
            plugin.muttSpawning = false;
        }
        if (!z.isValid()) {
            plugin.getLogger().warning("A Mutt was removed right after spawning in world '" + world.getName()
                    + "'. Check that monsters are allowed there (Multiverse: /mv modify set monsters true) and the difficulty is not Peaceful.");
            return;
        }
        mutts.put(z.getUniqueId(), info);
        if (activeEvent == EventType.BLOOD_MOON) buffMutt(z);
        if (killer != null) {
            Msg.send(killer, "<dark_red>☠ <red>" + Msg.esc(victim.getName()) + "'s Mutt <gray>has risen and hunts you!");
            Msg.sound(killer, "entity.zombie.ambient", 1f, 0.5f);
        }

        new BukkitRunnable() {
            int age = 0;

            @Override
            public void run() {
                if (!z.isValid() || state == State.RESETTING || state == State.WAITING) {
                    cancel();
                    return;
                }
                age += 10;
                int life = c.getInt("mutts.lifetime-seconds", 0);
                if (life > 0 && age >= life * 20) {
                    mutts.remove(z.getUniqueId());
                    z.remove();
                    cancel();
                    return;
                }
                Player target = nearestAllowed(info, z.getLocation());
                if (target != null) z.setTarget(target);
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    private static void setBase(LivingEntity e, Attribute a, double v) {
        AttributeInstance ai = e.getAttribute(a);
        if (ai != null) ai.setBaseValue(v);
    }

    private List<Player> allowedTargets(MuttInfo mi) {
        List<Player> out = new ArrayList<>();
        for (Tribute t : tributes.values()) {
            if (!t.alive) continue;
            boolean isKiller = mi.killer() != null && t.id.equals(mi.killer());
            boolean killerMate = teamMode && mi.killerTeam() >= 0 && t.team == mi.killerTeam();
            if (isKiller || killerMate) {
                Player p = Bukkit.getPlayer(t.id);
                if (p != null) out.add(p);
            }
        }
        if (out.isEmpty() && cfg().getBoolean("mutts.fallback-nearest-tribute", true)) {
            for (Tribute t : tributes.values()) {
                Player p = t.alive ? Bukkit.getPlayer(t.id) : null;
                if (p != null) out.add(p);
            }
        }
        return out;
    }

    private Player nearestAllowed(MuttInfo mi, Location from) {
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (Player p : allowedTargets(mi)) {
            if (p.getWorld() != from.getWorld()) continue;
            double d = p.getLocation().distanceSquared(from);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Used by the listener so Mutts ignore everyone except their designated prey. */
    public boolean muttMayTarget(Entity mutt, Entity target) {
        MuttInfo mi = mutts.get(mutt.getUniqueId());
        if (mi == null) return true;
        if (!(target instanceof Player p)) return false;
        return allowedTargets(mi).contains(p);
    }

    public boolean isMutt(Entity e) {
        return mutts.containsKey(e.getUniqueId());
    }

    public void handleMuttDeath(EntityDeathEvent e) {
        MuttInfo mi = mutts.remove(e.getEntity().getUniqueId());
        if (mi == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        if (cfg().getBoolean("mutts.drop-armor-on-death", true)) {
            for (ItemStack it : mi.armor()) if (valid(it)) e.getDrops().add(it.clone());
        }
    }

    private void removeMutts() {
        clearHorde();
        for (UUID id : new ArrayList<>(mutts.keySet())) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        mutts.clear();
    }

    // ------------------------------------------------------------------ death cam

    private void deathCam(Player victim, Player killer, Location loc, Tribute t, Cause cause, String detail) {
        FileConfiguration c = cfg();
        victim.setHealth(maxHealth(victim));
        victim.setFoodLevel(20);
        victim.setFireTicks(0);
        victim.setFreezeTicks(0);
        for (PotionEffect pe : new ArrayList<>(victim.getActivePotionEffects())) victim.removePotionEffect(pe.getType());
        plugin.lockMode(victim, GameMode.SPECTATOR);
        Location roam = safeSpectLoc(loc);
        showTitle(victim, "<red><bold>ELIMINATED", killer != null
                ? "<gray>Killed by <white>" + Msg.esc(killer.getName())
                : "<gray>" + Msg.esc(detail == null ? "You have fallen" : detail));

        boolean cam = c.getBoolean("death-cam.enabled", true) && killer != null && killer.isOnline() && isAlive(killer.getUniqueId());
        if (!cam) {
            victim.teleport(roam);
            return;
        }
        int secs = c.getInt("death-cam.seconds", 6);
        UUID vid = victim.getUniqueId();
        deathCam.add(vid);
        if (c.getBoolean("death-cam.overlay", true)) victim.getInventory().setHelmet(new ItemStack(Material.CARVED_PUMPKIN));
        String weapon = weaponName(t.lastWeapon);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (victim.isOnline() && killer.isOnline() && deathCam.contains(vid)) {
                victim.teleport(killer.getLocation());
                victim.setSpectatorTarget(killer);
            }
        }, 2L);
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 10;
                if (!victim.isOnline() || !deathCam.contains(vid)) {
                    cancel();
                    return;
                }
                if (ticks >= secs * 20 || !killer.isOnline()) {
                    endCam(victim, roam);
                    cancel();
                    return;
                }
                if (victim.getSpectatorTarget() == null && ticks > 20) victim.setSpectatorTarget(killer);
                double hearts = Math.round(killer.getHealth() / 2.0 * 10) / 10.0;
                victim.sendActionBar(Msg.mm("<red><bold>▶ REPLAY <gray>| <white>" + Msg.esc(killer.getName())
                        + " <gray>used <white>" + weapon + " <gray>| <red>" + hearts + " ♥ left"));
            }
        }.runTaskTimer(plugin, 4L, 10L);
    }

    private void endCam(Player v, Location roam) {
        deathCam.remove(v.getUniqueId());
        v.setSpectatorTarget(null);
        v.getInventory().setHelmet(null);
        v.teleport(roam);
    }

    // ------------------------------------------------------------------ win / end

    private void checkWin() {
        if (state != State.RUNNING || startedWith < 2) return;
        Map<Integer, List<Tribute>> alive = new HashMap<>();
        for (Tribute t : tributes.values()) if (t.alive) alive.computeIfAbsent(t.team, k -> new ArrayList<>()).add(t);
        if (alive.size() > 1) return;
        endGame(alive.isEmpty() ? new ArrayList<>() : alive.values().iterator().next());
    }

    private void endTimeout() {
        Map<Integer, Integer> teamKills = new HashMap<>();
        Map<Integer, List<Tribute>> alive = new HashMap<>();
        for (Tribute t : tributes.values()) {
            teamKills.merge(t.team, t.kills, Integer::sum);
            if (t.alive) alive.computeIfAbsent(t.team, k -> new ArrayList<>()).add(t);
        }
        int best = -1;
        for (int team : alive.keySet()) best = Math.max(best, teamKills.getOrDefault(team, 0));
        List<Tribute> winners = new ArrayList<>();
        for (Map.Entry<Integer, List<Tribute>> e : alive.entrySet())
            if (teamKills.getOrDefault(e.getKey(), 0) == best) winners.addAll(e.getValue());
        broadcast("<yellow><bold>Time is up! <gray>The survivor with the most kills takes the crown.");
        endGame(winners);
    }

    private void endGame(List<Tribute> winners) {
        if (state != State.RUNNING) return;
        state = State.ENDING;
        endTimer = Math.max(3, cfg().getInt("game.end-delay-seconds", 10));
        clearHorde();

        Set<UUID> winIds = new HashSet<>();
        for (Tribute t : winners) winIds.add(t.id);
        for (Tribute t : tributes.values())
            plugin.stats().record(t.id, t.name, t.kills, t.survived, winIds.contains(t.id), !t.alive);
        plugin.stats().save();

        StringBuilder names = new StringBuilder();
        for (Tribute t : winners) {
            if (names.length() > 0) names.append("<gray>, <white>");
            names.append(Msg.esc(t.name));
        }
        String nm = winners.isEmpty() ? "Nobody" : names.toString();
        for (Player p : online()) {
            boolean won = winIds.contains(p.getUniqueId());
            showTitle(p, won ? "<gold><bold>VICTORY!" : "<red><bold>GAME OVER",
                    "<yellow>" + nm + (winners.size() > 1 ? " <gray>win" : " <gray>wins"));
            Msg.sound(p, won ? "ui.toast.challenge_complete" : "entity.wither.death", 1f, 1f);
        }
        broadcast("<gold><bold>" + (winners.isEmpty() ? "The games ended with no victor." : "The victor(s): <white>" + nm));
        List<Tribute> byKills = new ArrayList<>(tributes.values());
        byKills.sort((a, b) -> Integer.compare(b.kills, a.kills));
        for (int i = 0; i < Math.min(3, byKills.size()); i++) {
            Tribute t = byKills.get(i);
            if (t.kills > 0) broadcast("<gray>#" + (i + 1) + " <white>" + Msg.esc(t.name) + " <red>" + t.kills + " kills <gray>| survived <white>" + fmtTime(t.survived));
        }

        if (!winners.isEmpty()) {
            Color color = Color.fromRGB(PALETTE[winners.get(0).team % PALETTE.length].value());
            List<Tribute> w = new ArrayList<>(winners);
            int pulses = endTimer * 2;
            new BukkitRunnable() {
                int i = 0;

                @Override
                public void run() {
                    if (state != State.ENDING || i++ >= pulses) {
                        cancel();
                        return;
                    }
                    for (Tribute t : w) {
                        Player p = t.left ? null : Bukkit.getPlayer(t.id);
                        if (p == null) continue;
                        launchFirework(p.getLocation().add(rng.nextInt(7) - 3, 1, rng.nextInt(7) - 3), color);
                    }
                }
            }.runTaskTimer(plugin, 10L, 10L);
        }
    }

    private void launchFirework(Location l, Color color) {
        Firework fw = world.spawn(l, Firework.class, f -> {
            FireworkMeta m = f.getFireworkMeta();
            m.addEffect(FireworkEffect.builder().withColor(color).withFade(Color.WHITE)
                    .with(FireworkEffect.Type.BALL_LARGE).trail(true).build());
            m.setPower(0);
            f.setFireworkMeta(m);
        });
        Bukkit.getScheduler().runTaskLater(plugin, fw::detonate, 8L);
    }

    // ------------------------------------------------------------------ finish + map reset engine

    private void finish() {
        state = State.RESETTING;
        for (Tribute t : tributes.values()) {
            deathCam.remove(t.id);
            Player p = t.left ? null : Bukkit.getPlayer(t.id);
            if (p != null && t.snapshot != null) {
                p.getInventory().clear();
                t.snapshot.restore(p, plugin);
            }
            plugin.unregister(t.id);
        }
        for (Map.Entry<UUID, PlayerSnapshot> e : spectators.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) e.getValue().restore(p, plugin);
            plugin.unregister(e.getKey());
        }
        tributes.clear();
        spectators.clear();
        for (Team tm : new ArrayList<>(board.getTeams())) tm.unregister();
        removeMutts();
        restoreWorld();
        beginRestore();
    }

    private void restoreWorld() {
        WorldBorder wb = world.getWorldBorder();
        if (origBorderCenter != null) wb.setCenter(origBorderCenter);
        if (origBorderSize > 0) wb.setSize(origBorderSize);
        world.setStorm(origStorm);
        world.setThundering(origThunder);
        world.setTime(origTime);
        if (origDifficulty != null) world.setDifficulty(origDifficulty);
        activeEvent = null;
    }

    /** Lightweight region reset: only blocks that actually changed are restored, spread over several ticks. */
    private void beginRestore() {
        List<Map.Entry<BlockKey, BlockData>> entries = new ArrayList<>(blockLog.entrySet());
        int per = Math.max(100, cfg().getInt("reset.blocks-per-tick", 5000));
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                int end = Math.min(entries.size(), i + per);
                for (; i < end; i++) {
                    BlockKey k = entries.get(i).getKey();
                    world.getBlockAt(k.x(), k.y(), k.z()).setBlockData(entries.get(i).getValue(), false);
                }
                if (i >= entries.size()) {
                    cancel();
                    finishReset();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void finishReset() {
        blockLog.clear();
        protectedBlocks.clear();
        airdrops.clear();
        for (Entity e : world.getEntities()) {
            if (!arena.contains(e.getLocation(), radius())) continue;
            if (e instanceof Item || e instanceof ExperienceOrb || e instanceof AbstractArrow
                    || e instanceof FallingBlock || e instanceof Firework || e instanceof TNTPrimed) e.remove();
        }
        sidebarEntries.clear();
        elapsed = 0;
        state = State.WAITING;
    }

    public void shutdown() {
        loop.cancel();
        for (Tribute t : new ArrayList<>(tributes.values())) {
            Player p = Bukkit.getPlayer(t.id);
            if (p != null && !t.left && t.snapshot != null) {
                p.getInventory().clear();
                t.snapshot.restore(p, plugin);
            }
            plugin.unregister(t.id);
        }
        for (Map.Entry<UUID, PlayerSnapshot> e : spectators.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) e.getValue().restore(p, plugin);
            plugin.unregister(e.getKey());
        }
        tributes.clear();
        spectators.clear();
        removeMutts();
        if (state == State.FREEZE || state == State.RUNNING || state == State.ENDING) restoreWorld();
        for (Map.Entry<BlockKey, BlockData> e : blockLog.entrySet())
            world.getBlockAt(e.getKey().x(), e.getKey().y(), e.getKey().z()).setBlockData(e.getValue(), false);
        blockLog.clear();
    }

    // ------------------------------------------------------------------ block tracking (used by the listener)

    private boolean tracking() {
        return state == State.FREEZE || state == State.RUNNING || state == State.ENDING;
    }

    public void record(Block b, boolean withNeighbors) {
        if (!tracking() || b.getWorld() != world || !arena.contains(b.getLocation(), radius())) return;
        blockLog.putIfAbsent(BlockKey.of(b), b.getBlockData());
        if (withNeighbors) {
            for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block n = b.getRelative(f);
                blockLog.putIfAbsent(BlockKey.of(n), n.getBlockData());
            }
        }
    }

    public void record(BlockState s) {
        if (!tracking() || s.getWorld() != world || !arena.contains(s.getLocation(), radius())) return;
        blockLog.putIfAbsent(BlockKey.of(s.getLocation()), s.getBlockData());
    }

    public boolean isProtected(Block b) {
        return tracking() && protectedBlocks.contains(BlockKey.of(b));
    }

    public boolean allowBreak() { return cfg().getBoolean("game.allow-block-break", true); }
    public boolean allowPlace() { return cfg().getBoolean("game.allow-block-place", true); }

    public void handleMove(PlayerMoveEvent e) {
        if (state != State.FREEZE || !tributes.containsKey(e.getPlayer().getUniqueId())) return;
        Location from = e.getFrom(), to = e.getTo();
        if (to == null) return;
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            e.setTo(back);
        }
    }

    // ------------------------------------------------------------------ sidebar

    private void updateSidebar() {
        for (String s : sidebarEntries) board.resetScores(s);
        sidebarEntries.clear();
        List<String> lines = new ArrayList<>();
        lines.add("<dark_gray>───────────────");
        switch (state) {
            case FREEZE -> {
                lines.add("<gray>Arena: <white>" + Msg.esc(arena.name));
                lines.add("<gray>Mode: <white>" + (teamMode ? "Teams" : "Solo"));
                lines.add("<gray>Tributes: <green>" + tributes.size());
                lines.add("<gray>Weather: " + weatherName());
                lines.add("<yellow>Starting in <white>" + countdown + "s");
            }
            case RUNNING -> {
                int duration = cfg().getInt("game.duration-seconds", 300);
                lines.add("<gray>Tributes: <green>" + aliveCount());
                lines.add("<gray>Time left: <yellow>" + fmtTime(duration - elapsed));
                lines.add("<gray>Border: <aqua>" + (int) world.getWorldBorder().getSize());
                lines.add("<gray>Weather: " + weatherName());
                lines.add("<gray>Airdrop: <gold>" + Math.max(0, nextAirdropAt - elapsed) + "s");
                lines.add(activeEvent != null
                        ? "<gray>Event: <red>" + activeEvent.name().replace('_', ' ') + " <white>" + Math.max(0, eventEndsAt - elapsed) + "s"
                        : "<gray>Next event: <white>" + Math.max(0, nextEventAt - elapsed) + "s");
            }
            case ENDING -> lines.add("<gold>Game over!");
            default -> lines.add("<gray>Resetting map...");
        }
        lines.add("<dark_gray>───────────────<reset>");
        int score = lines.size();
        int idx = 0;
        for (String line : lines) {
            String entry = LegacyComponentSerializer.legacySection().serialize(Msg.mm(line)) + "\u00a7" + Integer.toHexString(idx++);
            sidebar.getScore(entry).setScore(score--);
            sidebarEntries.add(entry);
        }
    }
}
