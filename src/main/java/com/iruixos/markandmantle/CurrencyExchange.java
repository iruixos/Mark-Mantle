package com.iruixos.markandmantle;

import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

/** Rates are whole lots. Nine lots use the same counts in blocks, without rounding. */
record CurrencyExchange(boolean enabled, Rate sell, Rate buy) {
    static final CurrencyExchange DEFAULT = new CurrencyExchange(true, new Rate(1, 3), new Rate(1, 4));
    static final CurrencyExchange DISABLED = new CurrencyExchange(false, DEFAULT.sell, DEFAULT.buy);
    static final String KEY = "currency-exchange";
    static final String SELL = "diamond-to-emerald", BUY = "emerald-to-diamond";

    record Rate(int diamonds, int emeralds) {
        Rate {
            if (diamonds < 1 || diamonds > 64 || emeralds < 1 || emeralds > 64)
                throw new IllegalArgumentException("Exchange quantities must be whole numbers from 1 to 64");
        }
    }

    CurrencyExchange {
        if (sell.emeralds * buy.diamonds >= buy.emeralds * sell.diamonds)
            throw new IllegalArgumentException("Selling diamonds must return fewer emeralds per diamond than buying costs");
    }

    static CurrencyExchange read(Object raw) {
        if (raw == null) return DEFAULT;
        if (!(raw instanceof ConfigurationSection section)
                || !Set.of("enabled", SELL, BUY).containsAll(section.getKeys(false))
                || !(section.get("enabled", true) instanceof Boolean enabled))
            throw new IllegalArgumentException("Invalid currency-exchange settings");
        return new CurrencyExchange(enabled, rate(section.get(SELL), DEFAULT.sell), rate(section.get(BUY), DEFAULT.buy));
    }

    private static Rate rate(Object value, Rate fallback) {
        if (value == null) return fallback;
        if (!(value instanceof ConfigurationSection section)
                || !section.getKeys(false).equals(Set.of("diamonds", "emeralds"))
                || !(section.get("diamonds") instanceof Integer diamonds)
                || !(section.get("emeralds") instanceof Integer emeralds))
            throw new IllegalArgumentException("Each rate needs whole diamonds and emeralds");
        return new Rate(diamonds, emeralds);
    }

    // A ware returning currency must not improve either rate, even if the price includes that currency.
    void checkWare(ItemStack goods, EmeraldPrice price) {
        Material type = goods.getType();
        int quantity = goods.getAmount() * (type == Material.DIAMOND_BLOCK || type == Material.EMERALD_BLOCK ? 9 : 1);
        int emeralds = price.total(), diamonds = price.diamondTotal();
        boolean bypass = switch (type) {
            case DIAMOND, DIAMOND_BLOCK -> quantity > diamonds
                    && (!enabled || emeralds * buy.diamonds < (quantity - diamonds) * buy.emeralds);
            case EMERALD, EMERALD_BLOCK -> quantity > emeralds
                    && (!enabled || diamonds * sell.emeralds < (quantity - emeralds) * sell.diamonds);
            default -> false;
        };
        if (bypass)
            throw new IllegalArgumentException("This currency offer bypasses the trader exchange settings");
    }

    String display() {
        return (enabled ? "On" : "Off") + " · " + sell.diamonds + " D → " + sell.emeralds + " E, "
                + buy.emeralds + " E → " + buy.diamonds + " D";
    }
}
