package com.iruixos.markandmantle;

import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import org.bukkit.configuration.ConfigurationSection;

/** Advertised denominations. Blocks can substitute for nine loose units of the same material. */
public record EmeraldPrice(int emeralds, int blocks, int diamonds, int diamondBlocks) {
    public static final int BLOCK_VALUE = 9;
    public static final int MAX_EMERALDS = 21_312;
    static final Set<String> KEYS = Set.of("emeralds", "blocks", "diamonds", "diamond-blocks");

    public EmeraldPrice(int emeralds, int blocks) { this(emeralds, blocks, 0, 0); }

    public EmeraldPrice {
        long green = (long) blocks * BLOCK_VALUE + emeralds;
        long blue = (long) diamondBlocks * BLOCK_VALUE + diamonds;
        if (emeralds < 0 || blocks < 0 || diamonds < 0 || diamondBlocks < 0 || green + blue == 0
                || Math.ceilDiv(green, 64 * BLOCK_VALUE) + Math.ceilDiv(blue, 64 * BLOCK_VALUE) > 37)
            throw new IllegalArgumentException("Use a positive price that fits in 37 stacks of blocks, with no negative quantities");
    }

    /** Emerald subtotal, retained for existing callers. */
    public int total() { return blocks * BLOCK_VALUE + emeralds; }
    public int diamondTotal() { return diamondBlocks * BLOCK_VALUE + diamonds; }

    public static EmeraldPrice read(Object value) {
        if (value instanceof Integer loose) return new EmeraldPrice(loose, 0);
        if (!(value instanceof ConfigurationSection section) || !KEYS.containsAll(section.getKeys(false)))
            throw new IllegalArgumentException("Expected an integer or blocks, emeralds, diamond-blocks and/or diamonds");
        return new EmeraldPrice(quantity(section, "emeralds"), quantity(section, "blocks"),
                quantity(section, "diamonds"), quantity(section, "diamond-blocks"));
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
        var text = new StringJoiner(" + ");
        if (blocks > 0) text.add(count(blocks, "emerald block"));
        if (emeralds > 0) text.add(count(emeralds, "emerald"));
        if (diamondBlocks > 0) text.add(count(diamondBlocks, "diamond block"));
        if (diamonds > 0) text.add(count(diamonds, "diamond"));
        return text.toString();
    }

    String totals() { return new EmeraldPrice(total(), 0, diamondTotal(), 0).display(); }
}
