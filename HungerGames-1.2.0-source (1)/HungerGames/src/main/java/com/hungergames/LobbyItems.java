package com.hungergames;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/** The hotbar items every player in the waiting lobby gets. */
final class LobbyItems {
    static final String VOTE_MAP = "vote_map";
    static final String VOTE_MODE = "vote_mode";
    static final String LEAVE = "leave";

    private final NamespacedKey key;

    LobbyItems(HungerGamesPlugin plugin) {
        this.key = new NamespacedKey(plugin, "lobby_item");
    }

    private ItemStack make(Material m, String name, String id, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.mm(name).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(Msg.mm(s).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        it.setItemMeta(meta);
        return it;
    }

    void give(Player p, boolean mapVote, boolean modeVote) {
        PlayerInventory inv = p.getInventory();
        if (mapVote) inv.setItem(0, make(Material.MAP, "<yellow><bold>Vote Map <gray>(Right Click)", VOTE_MAP,
                "<gray>Vote for the arena you want to play on."));
        if (modeVote) inv.setItem(1, make(Material.WHITE_BANNER, "<aqua><bold>Vote Mode <gray>(Right Click)", VOTE_MODE,
                "<gray>Vote for Solo or Teams."));
        inv.setItem(8, make(Material.RED_BED, "<red><bold>Leave Lobby <gray>(Right Click)", LEAVE,
                "<gray>Leave the waiting lobby."));
        inv.setHeldItemSlot(0);
    }

    /** @return the lobby item id of the stack, or null if it is not a lobby item. */
    String idOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }
}
