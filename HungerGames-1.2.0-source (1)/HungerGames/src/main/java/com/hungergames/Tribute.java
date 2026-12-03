package com.hungergames;

import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Per-player state inside a running game. */
final class Tribute {
    final UUID id;
    final String name;
    PlayerSnapshot snapshot;
    boolean alive = true;
    boolean left = false;
    int kills;
    int team;
    int survived;          // seconds
    int cold;              // winter exposure counter
    int strikeCooldown;    // thunderstorm
    Location spawn;
    Location deathLoc;
    UUID lastAttacker;
    long lastAttackAt;
    ItemStack lastWeapon;
    String lastMuttOf;

    Tribute(UUID id, String name) {
        this.id = id;
        this.name = name;
    }
}
