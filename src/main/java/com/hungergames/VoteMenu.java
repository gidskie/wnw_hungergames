package com.hungergames;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.Map;

/** Marker holder for the lobby voting menus. slotKeys maps a slot to the option it votes for. */
final class VoteMenu implements InventoryHolder {
    enum Kind { MAP, MODE }

    final Kind kind;
    final Map<Integer, String> slotKeys = new HashMap<>();
    Inventory inventory;

    VoteMenu(Kind kind) {
        this.kind = kind;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
