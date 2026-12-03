package com.hungergames;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * PlaceholderAPI expansion. Only ever loaded when PlaceholderAPI is installed (see HungerGamesPlugin).
 *
 * %hungergames_kills%  %hungergames_wins%  %hungergames_deaths%  %hungergames_games%
 * %hungergames_survival_best%  %hungergames_survival_total%        (seconds)
 * %hungergames_top_<kills|wins|survival|games|deaths>_<1-100>_<name|value>%
 */
final class PapiExpansion extends PlaceholderExpansion {
    private static final List<String> TYPES = List.of("kills", "wins", "survival", "games", "deaths");
    private final HungerGamesPlugin plugin;

    private PapiExpansion(HungerGamesPlugin plugin) {
        this.plugin = plugin;
    }

    static void hook(HungerGamesPlugin plugin) {
        new PapiExpansion(plugin).register();
    }

    @Override
    public String getIdentifier() {
        return "hungergames";
    }

    @Override
    public String getAuthor() {
        List<String> authors = plugin.getPluginMeta().getAuthors();
        return authors.isEmpty() ? "HungerGames" : String.join(", ", authors);
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String key = params.toLowerCase(Locale.ROOT);

        if (key.startsWith("top_")) {
            String[] p = key.split("_");
            if (p.length != 4 || !TYPES.contains(p[1]) || !(p[3].equals("name") || p[3].equals("value"))) return null;
            int n;
            try {
                n = Integer.parseInt(p[2]);
            } catch (NumberFormatException ex) {
                return null;
            }
            if (n < 1 || n > 100) return null;
            List<Map.Entry<UUID, StatsManager.Stats>> top = plugin.stats().top(p[1], n);
            if (top.size() < n) return p[3].equals("name") ? "-" : "0";
            StatsManager.Stats s = top.get(n - 1).getValue();
            return p[3].equals("name") ? s.name : String.valueOf(StatsManager.value(s, p[1]));
        }

        if (player == null) return "0";
        StatsManager.Stats s = plugin.stats().get(player.getUniqueId());
        return switch (key) {
            case "kills" -> s == null ? "0" : String.valueOf(s.kills);
            case "wins" -> s == null ? "0" : String.valueOf(s.wins);
            case "deaths" -> s == null ? "0" : String.valueOf(s.deaths);
            case "games" -> s == null ? "0" : String.valueOf(s.games);
            case "survival_best" -> s == null ? "0" : String.valueOf(s.survivalBest);
            case "survival_total" -> s == null ? "0" : String.valueOf(s.survivalTotal);
            default -> null;
        };
    }
}
