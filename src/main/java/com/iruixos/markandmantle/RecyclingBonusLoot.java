package com.iruixos.markandmantle;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** Each entry in the highest eligible reputation table rolls independently. */
final class RecyclingBonusLoot {
    private enum Mode { PER_PIECE, PER_EXCHANGE }
    private record Drop(Material item, double chance, int min, int max) {}
    private final NavigableMap<Long, List<Drop>> tables = new TreeMap<>();
    private final Mode mode;
    private final boolean enabled;

    RecyclingBonusLoot(ConfigurationSection config) {
        var loot = config.getConfigurationSection("bonus-loot");
        if (loot == null || !loot.isBoolean("enabled")) throw invalid("enabled", "expected true or false");
        enabled = loot.getBoolean("enabled");
        try { mode = Mode.valueOf(loot.getString("roll-mode", "").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException invalidMode) { throw invalid("roll-mode", "expected PER_PIECE or PER_EXCHANGE"); }
        var groups = loot.getConfigurationSection("tables");
        if (groups == null) throw invalid("tables", "expected a mapping of reputation tables");
        for (String name : groups.getKeys(false)) {
            String path = "tables." + name;
            String minimum = path + ".min-reputation";
            long reputation = loot.getLong(minimum, -1);
            if ((!loot.isInt(minimum) && !loot.isLong(minimum)) || reputation < 0)
                throw invalid(minimum, "expected a nonnegative whole number");
            var entries = loot.getConfigurationSection(path + ".drops");
            if (entries == null) throw invalid(path + ".drops", "expected a mapping of payout materials");
            if (tables.putIfAbsent(reputation, readDrops(entries, path + ".drops")) != null)
                throw invalid(minimum, "two tables share this reputation threshold");
        }
    }

    private static List<Drop> readDrops(ConfigurationSection entries, String path) {
        var drops = new EnumMap<Material, Drop>(Material.class);
        for (String name : entries.getKeys(false)) {
            String entry = path + "." + name;
            var item = Material.getMaterial(name.toUpperCase(Locale.ROOT));
            if (!RecyclingRates.payoutMaterial(item)) throw invalid(entry, "expected a Minecraft item material");
            var row = entries.getConfigurationSection(name);
            if (row == null || !(row.get("chance") instanceof Number number))
                throw invalid(entry + ".chance", "expected a percentage from 0 to 100");
            double chance = number.doubleValue();
            if (!Double.isFinite(chance) || chance < 0 || chance > 100)
                throw invalid(entry + ".chance", "expected a percentage from 0 to 100");
            int min = row.getInt("min"), max = row.getInt("max");
            if (!row.isInt("min") || min < 1)
                throw invalid(entry + ".min", "expected a positive whole quantity");
            if (!row.isInt("max") || max < min || max > RecyclingRates.CHEST_SLOTS * item.getMaxStackSize())
                throw invalid(entry + ".max", "expected a whole quantity at or above min and at most 27 stacks");
            if (drops.put(item, new Drop(item, chance, min, max)) != null) throw invalid(entry, "duplicate item material");
        }
        return List.copyOf(drops.values());
    }

    private static IllegalArgumentException invalid(String path, String reason) {
        return RecyclingRates.invalid("bonus-loot." + path, reason);
    }

    Map<Material, Integer> roll(List<UUID> ids, LongSupplier reputation, RecyclingGear issuer) {
        if (!enabled || tables.isEmpty()) return Map.of();
        var table = tables.floorEntry(reputation.getAsLong());
        if (table == null || table.getValue().isEmpty()) return Map.of();
        var awards = new EnumMap<Material, Integer>(Material.class);
        if (mode == Mode.PER_PIECE) {
            for (UUID id : ids) rollTable(table.getValue(), issuer.bonusRandom("piece/" + id), awards);
        } else {
            String batch = ids.stream().sorted().map(UUID::toString).collect(Collectors.joining("/"));
            rollTable(table.getValue(), issuer.bonusRandom("exchange/" + batch), awards);
        }
        return awards;
    }

    private static void rollTable(List<Drop> drops, RandomGenerator random, Map<Material, Integer> awards) {
        for (Drop drop : drops) {
            if (random.nextDouble(100) < drop.chance())
                awards.merge(drop.item(), random.nextInt(drop.min(), drop.max() + 1), Integer::sum);
        }
    }
}
