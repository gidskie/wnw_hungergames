package com.hungergames;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * Keeps the admin's config.yml across plugin updates: the old file is backed up, every value the admin set is kept
 * and any new options are added with their comments.
 */
final class ConfigUpdater {
    private static final String VERSION_KEY = "config-version";
    private static final String VERSION_LINE_PREFIX = "config-version:";
    /** Options that no longer exist; they are not carried over. */
    private static final List<String> OBSOLETE = List.of("game.final-kill-slow-motion", "game.slow-motion-tick-rate");
    /** Events that were added after the first release. */
    private static final List<String> NEWER_EVENTS = List.of("ACID_RAIN", "MUTT_HORDE", "EXTREME_HUNGER");

    private ConfigUpdater() {}

    static void update(HungerGamesPlugin plugin, boolean existedBefore) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        String current = plugin.getPluginMeta().getVersion();
        try {
            if (!existedBefore) {
                stampVersion(file, current);
                return;
            }
            YamlConfiguration user = YamlConfiguration.loadConfiguration(file);
            String old = user.getString(VERSION_KEY);
            if (current.equals(old)) return;

            YamlConfiguration merged = new YamlConfiguration();
            try (InputStream in = plugin.getResource("config.yml")) {
                if (in == null) return;
                merged.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            migrate(user, merged, old);

            int added = 0;
            for (String path : merged.getKeys(true)) {
                if (!merged.isConfigurationSection(path) && !path.equals(VERSION_KEY) && !user.contains(path, true)) added++;
            }
            for (String path : user.getKeys(true)) {
                if (user.isConfigurationSection(path) || path.equals(VERSION_KEY) || OBSOLETE.contains(path)) continue;
                merged.set(path, user.get(path));
            }
            merged.set(VERSION_KEY, current);

            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path backup = file.toPath().resolveSibling("config-backup-" + (old == null ? "old" : old) + "-" + stamp + ".yml");
            Files.copy(file.toPath(), backup);
            merged.save(file);
            plugin.getLogger().info("config.yml updated to " + current + ": " + added + " new option(s) added, your values were kept. "
                    + "Previous config saved as " + backup.getFileName() + ".");
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Could not update config.yml automatically (your file was left untouched)", ex);
        }
    }

    /** Fixes values from older versions that would otherwise stay wrong after the merge. */
    private static void migrate(YamlConfiguration user, YamlConfiguration defaults, String old) {
        // Configs from before versioning: make sure the events added later are enabled.
        if (old == null) {
            List<String> events = new ArrayList<>(user.getStringList("events.enabled-events"));
            if (!events.isEmpty()) {
                for (String name : NEWER_EVENTS) {
                    boolean present = false;
                    for (String e : events) if (e.toUpperCase(Locale.ROOT).equals(name)) present = true;
                    if (!present) events.add(name);
                }
                user.set("events.enabled-events", events);
            }
        }
        // Cornucopia tiers used to be based on a player count (max-alive); they are percentages now.
        for (Map<?, ?> tier : user.getMapList("loot.cornucopia.tiers")) {
            if (tier.containsKey("max-alive") && !tier.containsKey("max-alive-percent")) {
                user.set("loot.cornucopia.tiers", defaults.get("loot.cornucopia.tiers"));
                break;
            }
        }
    }

    /** Fresh install: only write the version, keep the default file exactly as shipped. */
    private static void stampVersion(File file, String version) throws Exception {
        List<String> lines = new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(VERSION_LINE_PREFIX)) {
                lines.set(i, VERSION_LINE_PREFIX + " \"" + version + "\"   # managed automatically - do not edit");
                Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
                return;
            }
        }
    }
}
