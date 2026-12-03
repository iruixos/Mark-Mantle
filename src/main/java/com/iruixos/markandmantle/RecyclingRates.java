package com.iruixos.markandmantle;

import com.iruixos.markandmantle.RecyclingGear.Issue;
import com.iruixos.markandmantle.RecyclingGear.Lot;
import com.iruixos.markandmantle.RecyclingGear.Tier;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;

final class RecyclingRates {
    static final String FILE = "recycling-rates.yml";
    static final int CHEST_SLOTS = 27;
    private final Map<Tier, Map<Material, Integer>> tiers = new EnumMap<>(Tier.class);
    private final Map<Material, Integer> perLevel, epicNetherite;
    private final Map<Material, Map<Material, Integer>> byMaterial = new EnumMap<>(Material.class);
    private final Map<Material, Integer> perEnchantment;
    private final int maxLevels, maxEnchantments;
    final RecyclingBonusLoot loot;

    static RecyclingRates load(MarkAndMantle plugin) throws IOException, InvalidConfigurationException {
        var folder = plugin.getDataFolder().toPath();
        var file = folder.resolve(FILE);
        var legacy = folder.resolve("recycling-bonuses.yml");
        if (Files.notExists(file) && Files.notExists(legacy)) plugin.saveResource(FILE, false);
        var config = Files.notExists(file) ? null : RecyclingConfigMigration.read(file);
        if (config == null || (!config.contains("enchantments") && config.contains("bonuses"))) {
            return RecyclingConfigMigration.merge(plugin, file, config, legacy);
        }
        var rates = new RecyclingRates(config);
        RecyclingConfigMigration.retireBonusFile(plugin, legacy);
        return rates;
    }

    RecyclingRates(ConfigurationSection config) {
        maxLevels = cap(config, "enchantments.total-levels.cap");
        perLevel = amounts(config, "enchantments.total-levels.payout");
        epicNetherite = amounts(config, "gear.epic-netherite");
        for (Tier tier : Tier.values()) {
            String path = "tiers." + tier.name().toLowerCase(Locale.ROOT);
            var base = amounts(config, path);
            if (base.isEmpty()) throw invalid(path, "supply at least one payout item");
            tiers.put(tier, base);
            var maximum = new EnumMap<Material, Integer>(Material.class);
            addItem(maximum, tier, maxLevels, true);
            if (slots(maximum) > CHEST_SLOTS)
                throw invalid(path, "one piece of gear with its base bonuses must fit in 27 chest slots");
        }
        maxEnchantments = cap(config, "enchantments.distinct.cap");
        perEnchantment = amounts(config, "enchantments.distinct.payout");
        var materials = config.getConfigurationSection("gear.materials");
        if (materials == null) throw invalid("gear.materials", "expected a mapping of equipment families");
        for (String key : materials.getKeys(false)) {
            String path = "gear.materials." + key;
            var supplement = amounts(config, path);
            checkSupplement(supplement, path);
            String prefix = key.toUpperCase(Locale.ROOT);
            boolean matched = false;
            for (Material material : Material.values()) {
                if (material.isLegacy() || !material.name().equals(prefix) && !material.name().startsWith(prefix + "_")) continue;
                if (byMaterial.putIfAbsent(material, supplement) != null)
                    throw invalid(path, "overlaps another material family for " + material);
                matched = true;
            }
            if (!matched) throw invalid(path, "unknown material family");
        }
        checkSupplement(Map.of(), "enchantments.distinct.payout");
        loot = new RecyclingBonusLoot(config);
    }

    private void checkSupplement(Map<Material, Integer> material, String path) {
        var maximum = new EnumMap<Material, Integer>(Material.class);
        maximum.putAll(material);
        perEnchantment.forEach((m, n) -> maximum.merge(m, maxEnchantments * n, Integer::sum));
        if (slots(maximum) > CHEST_SLOTS)
            throw invalid(path, "the guaranteed supplements for one piece must fit in 27 stacks");
    }

    private static int cap(ConfigurationSection config, String path) {
        int value = config.getInt(path, -1);
        if (!config.isInt(path) || value < 0 || value > RecyclingGear.MAX_ENCHANT_LEVELS)
            throw invalid(path, "expected a whole number from 0 to " + RecyclingGear.MAX_ENCHANT_LEVELS);
        return value;
    }

    static boolean payoutMaterial(Material material) {
        return material != null && !material.isLegacy() && material.isItem() && !material.isAir();
    }

    private static Map<Material, Integer> amounts(ConfigurationSection config, String path) {
        var section = config.getConfigurationSection(path);
        if (section == null) throw invalid(path, "expected a mapping of item materials to quantities");
        var amounts = new EnumMap<Material, Integer>(Material.class);
        for (String key : section.getKeys(false)) {
            Material material = Material.getMaterial(key.toUpperCase(Locale.ROOT));
            String entry = path + "." + key;
            if (!payoutMaterial(material)) throw invalid(entry, "expected a Minecraft item material");
            int count = section.getInt(key);
            int limit = CHEST_SLOTS * material.getMaxStackSize();
            if (!section.isInt(key) || count < 1 || count > limit)
                throw invalid(entry, "expected a whole quantity from 1 to " + limit);
            if (amounts.put(material, count) != null) throw invalid(entry, "item material appears twice");
        }
        return amounts;
    }

    static IllegalArgumentException invalid(String path, String reason) {
        return new IllegalArgumentException(FILE + " " + path + ": " + reason);
    }

    private void addItem(Map<Material, Integer> totals, Tier tier, int levels, boolean netherite) {
        tiers.get(tier).forEach((material, amount) -> totals.merge(material, amount, Integer::sum));
        int paidLevels = Math.min(levels, maxLevels);
        if (paidLevels > 0)
            perLevel.forEach((material, amount) -> totals.merge(material, amount * paidLevels, Integer::sum));
        if (tier == Tier.EPIC && netherite)
            epicNetherite.forEach((material, amount) -> totals.merge(material, amount, Integer::sum));
    }

    static int slots(Map<Material, Integer> totals) {
        return totals.entrySet().stream()
                .mapToInt(entry -> Math.ceilDiv(entry.getValue(), entry.getKey().getMaxStackSize())).sum();
    }

    List<Lot> payout(List<Issue> gear) {
        var totals = new EnumMap<Material, Integer>(Material.class);
        for (Issue issue : gear) {
            addItem(totals, issue.tier(), issue.enchantLevels(), issue.material().name().startsWith("NETHERITE_"));
            byMaterial.getOrDefault(issue.material(), Map.of()).forEach((m, n) -> totals.merge(m, n, Integer::sum));
            int count = Math.min(issue.enchantments(), maxEnchantments);
            if (count > 0) perEnchantment.forEach((m, n) -> totals.merge(m, count * n, Integer::sum));
        }
        return stacks(totals);
    }

    static EnumMap<Material, Integer> totals(List<Lot> lots) {
        var totals = new EnumMap<Material, Integer>(Material.class);
        lots.forEach(lot -> totals.merge(lot.material(), lot.amount(), Integer::sum));
        return totals;
    }

    static List<Lot> stacks(Map<Material, Integer> totals) {
        var lots = new ArrayList<Lot>();
        totals.forEach((material, amount) -> {
            int stackSize = material.getMaxStackSize();
            for (int left = amount; left > 0; left -= stackSize)
                lots.add(new Lot(material, Math.min(left, stackSize)));
        });
        return List.copyOf(lots);
    }
}
