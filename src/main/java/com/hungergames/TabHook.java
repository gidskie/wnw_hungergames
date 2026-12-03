package com.hungergames;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Optional TAB integration (via reflection, so TAB is not needed to compile or run).
 * TAB owns every player's scoreboard team and blocks teams from other plugins, so our own
 * "hide name tags" team rule is overridden. When TAB is installed we ask TAB to hide the tag instead.
 */
final class TabHook {
    private static boolean tried, ok;
    private static Object api, nameTags;
    private static Method getPlayer, hide, show;

    private TabHook() {}

    private static boolean ensure() {
        if (tried) return ok;
        tried = true;
        try {
            if (!Bukkit.getPluginManager().isPluginEnabled("TAB")) return false;
            Class<?> apiClass = Class.forName("me.neznamy.tab.api.TabAPI");
            Class<?> playerClass = Class.forName("me.neznamy.tab.api.TabPlayer");
            Class<?> managerClass = Class.forName("me.neznamy.tab.api.nametag.NameTagManager");
            api = apiClass.getMethod("getInstance").invoke(null);
            nameTags = apiClass.getMethod("getNameTagManager").invoke(api);
            getPlayer = apiClass.getMethod("getPlayer", UUID.class);
            hide = managerClass.getMethod("hideNameTag", playerClass);
            show = managerClass.getMethod("showNameTag", playerClass);
            ok = api != null && nameTags != null;
        } catch (Throwable t) {
            ok = false;
        }
        return ok;
    }

    private static void call(Method m, Player p) {
        if (!ensure()) return;
        try {
            Object tp = getPlayer.invoke(api, p.getUniqueId());
            if (tp != null) m.invoke(nameTags, tp);
        } catch (Throwable ignored) {
            // TAB API changed or the player is not loaded in TAB yet - ignore
        }
    }

    static void hide(Player p) { if (ensure()) call(hide, p); }

    static void show(Player p) { if (ensure()) call(show, p); }
}
