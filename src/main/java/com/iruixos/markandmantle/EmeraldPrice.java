package com.iruixos.markandmantle;

import java.util.Locale;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;

/** The two amounts describe the advertised price. Either currency can pay its total. */
public record EmeraldPrice(int emeralds, int blocks) {
    public static final int BLOCK_VALUE = 9;
    public static final int MAX_EMERALDS = 21_312;

    public EmeraldPrice {
        long total = (long) blocks * BLOCK_VALUE + emeralds;
        if (emeralds < 0 || blocks < 0 || total < 1 || total > MAX_EMERALDS)
            throw new IllegalArgumentException("Price must be 1 to 21,312 emeralds, with no negative quantities");
    }

    public int total() { return blocks * BLOCK_VALUE + emeralds; }

    public static EmeraldPrice read(Object value) {
        if (value instanceof Integer loose) return new EmeraldPrice(loose, 0);
        if (!(value instanceof ConfigurationSection section)
                || !Set.of("emeralds", "blocks").containsAll(section.getKeys(false)))
            throw new IllegalArgumentException("Expected an emerald price or a mapping with emeralds and/or blocks");
        return new EmeraldPrice(quantity(section, "emeralds"), quantity(section, "blocks"));
    }

    private static int quantity(ConfigurationSection section, String key) {
        Object value = section.get(key, 0);
        if (value instanceof Integer count) return count;
        throw new IllegalArgumentException(key + " must be a whole number");
    }

    static String count(int amount, String unit) {
        return String.format(Locale.ROOT, "%,d %s%s", amount, unit, amount == 1 ? "" : "s");
    }

    public String display() {
        if (blocks == 0) return count(emeralds, "emerald");
        String blockText = count(blocks, "emerald block");
        return emeralds == 0 ? blockText : blockText + " + " + count(emeralds, "emerald");
    }
}
