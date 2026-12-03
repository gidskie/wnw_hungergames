package com.hungergames;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.Collection;

/** Everything needed to put a player back exactly how they were before joining a game. */
public final class PlayerSnapshot {
    private final Location location;
    private final ItemStack[] contents;
    private final GameMode mode;
    private final double health;
    private final int food;
    private final float saturation;
    private final int level;
    private final float exp;
    private final Collection<PotionEffect> effects;
    private final Scoreboard scoreboard;
    private final boolean allowFlight;

    private PlayerSnapshot(Player p) {
        location = p.getLocation().clone();
        ItemStack[] c = p.getInventory().getContents();
        contents = new ItemStack[c.length];
        for (int i = 0; i < c.length; i++) contents[i] = c[i] == null ? null : c[i].clone();
        mode = p.getGameMode();
        health = p.getHealth();
        food = p.getFoodLevel();
        saturation = p.getSaturation();
        level = p.getLevel();
        exp = p.getExp();
        effects = new ArrayList<>(p.getActivePotionEffects());
        scoreboard = p.getScoreboard();
        allowFlight = p.getAllowFlight();
    }

    public static PlayerSnapshot capture(Player p) {
        return new PlayerSnapshot(p);
    }

    public void restore(Player p, HungerGamesPlugin plugin) {
        plugin.unlockMode(p.getUniqueId());
        TabHook.show(p);
        try {
            p.setSpectatorTarget(null);
        } catch (Exception ignored) {
        }
        p.getInventory().clear();
        p.getInventory().setContents(contents);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        p.addPotionEffects(effects);
        p.setGameMode(mode);
        p.setAllowFlight(allowFlight);
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(Math.max(1.0, Math.min(health, max == null ? 20.0 : max.getValue())));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setLevel(level);
        p.setExp(exp);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setGlowing(false);
        p.setScoreboard(scoreboard);
        p.teleport(location);
    }
}
