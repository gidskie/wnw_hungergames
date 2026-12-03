package com.hungergames;

import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;
import java.util.logging.Logger;

/** Weighted loot tables loaded from config.yml, including adaptive cornucopia tiers. */
public final class Loot {

    private record Entry(Material material, int weight, int min, int max, Map<Enchantment, Integer> enchants, String name) {}

    public record Tier(int maxPercent, int bonus, Table table) {}

    public static final class Table {
        private final List<Entry> entries = new ArrayList<>();
        private int totalWeight;
        public final int min, max;

        Table(List<?> items, int min, int max, Logger log) {
            this.min = Math.max(0, min);
            this.max = Math.max(this.min, max);
            if (items != null) for (Object o : items) parse(o, log);
        }

        private void parse(Object o, Logger log) {
            if (!(o instanceof Map<?, ?> m)) return;
            Object id = m.get("item");
            Material mat = id == null ? null : Material.matchMaterial(String.valueOf(id));
            if (mat == null || !mat.isItem()) {
                log.warning("Unknown loot item: " + id);
                return;
            }
            int weight = Math.max(1, toInt(m.get("weight"), 1));
            int[] amt = amount(m.get("amount"));
            Map<Enchantment, Integer> ench = new HashMap<>();
            if (m.get("enchants") instanceof Map<?, ?> em) {
                for (Map.Entry<?, ?> e : em.entrySet()) {
                    String key = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT);
                    Enchantment en = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key));
                    if (en != null) ench.put(en, toInt(e.getValue(), 1));
                    else log.warning("Unknown enchantment in loot: " + key);
                }
            }
            String name = m.get("name") == null ? null : String.valueOf(m.get("name"));
            entries.add(new Entry(mat, weight, amt[0], amt[1], ench, name));
            totalWeight += weight;
        }

        public List<ItemStack> roll(Random r) {
            return roll(r, min + r.nextInt(max - min + 1));
        }

        public List<ItemStack> roll(Random r, int count) {
            List<ItemStack> out = new ArrayList<>();
            if (entries.isEmpty()) return out;
            for (int i = 0; i < count; i++) out.add(build(pick(r), r));
            return out;
        }

        private Entry pick(Random r) {
            int roll = r.nextInt(totalWeight);
            for (Entry e : entries) {
                roll -= e.weight();
                if (roll < 0) return e;
            }
            return entries.get(entries.size() - 1);
        }

        private static ItemStack build(Entry e, Random r) {
            int amount = e.min() + (e.max() > e.min() ? r.nextInt(e.max() - e.min() + 1) : 0);
            ItemStack it = new ItemStack(e.material(), Math.max(1, Math.min(amount, e.material().getMaxStackSize())));
            for (Map.Entry<Enchantment, Integer> en : e.enchants().entrySet()) it.addUnsafeEnchantment(en.getKey(), en.getValue());
            if (e.name() != null) {
                ItemMeta meta = it.getItemMeta();
                if (meta != null) {
                    meta.displayName(Msg.mm(e.name()).decoration(TextDecoration.ITALIC, false));
                    it.setItemMeta(meta);
                }
            }
            return it;
        }
    }

    public final Table map, airdrop, cornucopia, hordeDrops;
    private final List<Tier> tiers = new ArrayList<>();

    public Loot(FileConfiguration c, Logger log) {
        map = table(c.getConfigurationSection("loot.map"), 2, 4, log);
        airdrop = table(c.getConfigurationSection("loot.airdrop"), 3, 6, log);
        cornucopia = table(c.getConfigurationSection("loot.cornucopia.base"), 6, 10, log);
        List<?> hd = c.getList("events.mutt-horde.drops");
        if (hd == null) {
            hd = List.of(
                    Map.<String, Object>of("item", "COAL", "weight", 8, "amount", "1-3"),
                    Map.<String, Object>of("item", "IRON_INGOT", "weight", 6, "amount", "1-2"),
                    Map.<String, Object>of("item", "GOLD_INGOT", "weight", 4, "amount", "1-2"),
                    Map.<String, Object>of("item", "DIAMOND", "weight", 1));
        }
        hordeDrops = new Table(hd, 1, 1, log);
        for (Map<?, ?> m : c.getMapList("loot.cornucopia.tiers")) {
            int maxPercent = toInt(m.get("max-alive-percent"), 0);
            int bonus = toInt(m.get("bonus-items"), 1);
            Object items = m.get("items");
            List<?> list = items instanceof List<?> l ? l : List.of();
            tiers.add(new Tier(maxPercent, bonus, new Table(list, bonus, bonus, log)));
        }
        tiers.sort(Comparator.comparingInt(Tier::maxPercent));
    }

    private static Table table(ConfigurationSection s, int dmin, int dmax, Logger log) {
        if (s == null) return new Table(List.of(), dmin, dmax, log);
        return new Table(s.getList("items"), s.getInt("min-items", dmin), s.getInt("max-items", dmax), log);
    }

    private static double percent(int alive, int total) {
        return total <= 0 ? 100.0 : alive * 100.0 / total;
    }

    /**
     * Cornucopia loot scales with the PERCENTAGE of tributes still alive (alive / players at the start),
     * so a small lobby does not get end-game loot from the first minute.
     */
    public List<ItemStack> cornucopia(Random r, int alive, int total) {
        List<ItemStack> out = cornucopia.roll(r);
        double pct = percent(alive, total);
        for (Tier t : tiers) {
            if (pct <= t.maxPercent()) {
                out.addAll(t.table().roll(r, t.bonus()));
                break;
            }
        }
        return out;
    }

    /** Which bonus tier (max-alive-percent) would apply right now, or -1. */
    public int tierFor(int alive, int total) {
        double pct = percent(alive, total);
        for (Tier t : tiers) if (pct <= t.maxPercent()) return t.maxPercent();
        return -1;
    }

    public static void fill(Inventory inv, List<ItemStack> items, Random r) {
        inv.clear();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inv.getSize(); i++) slots.add(i);
        Collections.shuffle(slots, r);
        for (int i = 0; i < items.size() && i < slots.size(); i++) inv.setItem(slots.get(i), items.get(i));
    }

    private static int toInt(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private static int[] amount(Object o) {
        if (o instanceof Number n) return new int[]{n.intValue(), n.intValue()};
        if (o instanceof String s && s.contains("-")) {
            String[] p = s.split("-", 2);
            try {
                int a = Integer.parseInt(p[0].trim());
                int b = Integer.parseInt(p[1].trim());
                return new int[]{Math.min(a, b), Math.max(a, b)};
            } catch (NumberFormatException ignored) {
            }
        }
        int v = toInt(o, 1);
        return new int[]{v, v};
    }
}
