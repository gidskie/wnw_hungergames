package com.hungergames;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

public final class Msg {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String DEFAULT_PREFIX = "<bold><grey>[<reset><yellow>Hunger Games<bold><grey>]<reset> ";
    private static String prefix = DEFAULT_PREFIX;

    private Msg() {}

    public static void init(FileConfiguration cfg) {
        prefix = cfg.getString("prefix", DEFAULT_PREFIX);
    }

    public static Component mm(String s) {
        return MM.deserialize(s);
    }

    public static Component prefixed(String s) {
        return MM.deserialize(prefix + s);
    }

    public static void send(Audience to, String s) {
        to.sendMessage(prefixed(s));
    }

    /** Escapes MiniMessage tags in user supplied text (player names, arena names...). */
    public static String esc(String s) {
        return MM.escapeTags(s);
    }

    public static void sound(Player p, String key, float volume, float pitch) {
        try {
            p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, volume, pitch));
        } catch (Exception ignored) {
            // invalid sound key in config - ignore
        }
    }
}
