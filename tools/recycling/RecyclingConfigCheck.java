package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Exercises the same startup entry point against the packaged RC13 and current JARs. */
public final class RecyclingConfigCheck {
    private static final Path file = Path.of("recycling-rates.yml");
    private static final Path legacy = Path.of("recycling-bonuses.yml");
    private static final Path archives = Path.of("migrations", "recycling");
    private static final UUID serial = new UUID(0, 14);
    private static final RecyclingGear.Issue sword = new RecyclingGear.Issue(serial, Material.IRON_SWORD,
            RecyclingGear.Tier.RARE, 5, 2);

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void fresh(MarkAndMantle plugin) throws Exception {
        RecyclingRates.load(plugin);
        try (var resource = plugin.getResource(file.toString())) {
            check(Arrays.equals(resource.readAllBytes(), Files.readAllBytes(file)), "fresh installation lost the example comments");
        }
        check(plugin.getResource(legacy.toString()) == null && Files.notExists(legacy) && Files.notExists(archives), "extra files on fresh install");
        var config = YamlConfiguration.loadConfiguration(file.toFile());
        config.set("gear.materials", Map.of());
        for (int[] sample : new int[][] {{12,12,12}, {12,3,8}, {1,12,11}, {0,12,10}, {12,0,2}, {0,0,0}}) {
            config.set("enchantments.distinct.cap", sample[0]);
            config.set("enchantments.total-levels.cap", sample[1]);
            config.save(file.toFile());
            var rates = RecyclingRates.load(plugin);
            var reward = RecyclingRates.totals(rates.payout(List.of(sword)));
            check(reward.get(Material.EMERALD) == 1 && reward.getOrDefault(Material.GOLD_NUGGET, 0) == sample[2],
                    "incorrect payment with independent caps " + Arrays.toString(sample));
        }
        System.out.println("PASS single annotated file on fresh startup, worked example and independently lowered or disabled caps");
    }

    private static String outcome(RecyclingRates rates) throws Exception {
        var issuer = new RecyclingGear(Path.of("issuer"));
        var price = RecyclingRates.totals(rates.payout(List.of(sword)));
        check(price.equals(Map.of(Material.DIAMOND, 2, Material.EMERALD, 6, Material.GOLD_NUGGET, 3, Material.COPPER_INGOT, 1)),
                "lost custom base, family or enchantment payments: " + price);
        var ids = List.of(serial, new UUID(0, 15));
        check(rates.loot.roll(ids, () -> 378, issuer).isEmpty(), "imported a lower bonus table");
        var rolled = rates.loot.roll(ids, () -> 379, issuer);
        check(rolled.get(Material.DIAMOND) == 3, "changed per-exchange roll or reputation threshold");
        return price + " / " + rolled;
    }

    private static void seedRc13(MarkAndMantle plugin) throws Exception {
        RecyclingRates.load(plugin);
        var base = YamlConfiguration.loadConfiguration(file.toFile());
        base.set("tiers.rare", Map.of("DIAMOND", 2));
        base.set("bonuses.epic-netherite", Map.of());
        base.set("bonuses.per-enchantment-level", Map.of("EMERALD", 2));
        base.set("bonuses.max-enchantment-levels", 3);
        base.save(file.toFile());
        var bonus = YamlConfiguration.loadConfiguration(legacy.toFile());
        bonus.set("gear.materials", Map.of("iron", Map.of("COPPER_INGOT", 1)));
        bonus.set("gear.per-enchantment", Map.of("GOLD_NUGGET", 3));
        bonus.set("gear.max-enchantments", 1);
        bonus.set("bonus-loot.roll-mode", "PER_EXCHANGE");
        bonus.set("bonus-loot.tables", null);
        bonus.set("bonus-loot.tables.custom.min-reputation", 379);
        bonus.set("bonus-loot.tables.custom.drops.DIAMOND", Map.of("chance", 100, "min", 3, "max", 3));
        bonus.set("bonus-loot.tables.custom.drops.COPPER_INGOT", Map.of("chance", 4.5, "min", 1, "max", 4));
        bonus.setComments("bonus-loot.tables.custom", List.of("Our custom reputation bracket."));
        bonus.save(legacy.toFile());
        Files.writeString(Path.of("rc13-result.txt"), outcome(RecyclingRates.load(plugin)));
        System.out.println("RC13 installed both settings files and priced gear at customized rates");
    }

    private static void expectFailure(MarkAndMantle plugin) throws Exception {
        try {
            RecyclingRates.load(plugin);
            throw new AssertionError("invalid or unwritable settings were accepted");
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException expected) {
            // Verify both original files in the caller.
        }
    }

    private static void upgrade(MarkAndMantle plugin) throws Exception {
        byte[] base = Files.readAllBytes(file), extra = Files.readAllBytes(legacy);
        Files.writeString(legacy, "gear: [");
        expectFailure(plugin);
        check(Arrays.equals(base, Files.readAllBytes(file)) && Files.readString(legacy).equals("gear: ["), "malformed bonus file was modified");
        Files.write(legacy, extra);
        var invalid = YamlConfiguration.loadConfiguration(file.toFile());
        invalid.set("bonuses.max-enchantment-levels", 13);
        invalid.save(file.toFile());
        byte[] invalidBase = Files.readAllBytes(file);
        expectFailure(plugin);
        check(Arrays.equals(invalidBase, Files.readAllBytes(file)) && Arrays.equals(extra, Files.readAllBytes(legacy)), "invalid settings were published");
        Files.write(file, base);
        Files.createFile(archives.getParent());
        expectFailure(plugin);
        check(Arrays.equals(base, Files.readAllBytes(file)) && Arrays.equals(extra, Files.readAllBytes(legacy)), "failed archive modified a source");
        Files.delete(archives.getParent());

        var rates = RecyclingRates.load(plugin);
        check(Files.readString(Path.of("rc13-result.txt")).equals(outcome(rates)), "Stored RC13 outcome differs from the current payout");
        check(Files.notExists(legacy) && Arrays.equals(base, Files.readAllBytes(archives.resolve(file + ".bak")))
                && Arrays.equals(extra, Files.readAllBytes(archives.resolve(legacy + ".bak"))), "missing exact original backups");
        var merged = YamlConfiguration.loadConfiguration(file.toFile());
        check(merged.getConfigurationSection("gear.epic-netherite").getKeys(false).isEmpty()
                && merged.getConfigurationSection("gear.materials").getKeys(false).equals(java.util.Set.of("iron"))
                && merged.getDouble("bonus-loot.tables.custom.drops.COPPER_INGOT.chance") == 4.5, "lost a custom mapping");
        String saved = Files.readString(file);
        check(saved.contains("2 x 1 + 5 x 2 = 12 nuggets") && saved.contains("Our custom reputation bracket.")
                && !merged.contains("bonuses") && !merged.contains("gear.per-enchantment"), "missing documentation or obsolete settings");
        Files.writeString(legacy, "# reinstated after publication\n");
        check(outcome(RecyclingRates.load(plugin)).equals(outcome(rates)) && Files.notExists(legacy)
                && Files.isRegularFile(archives.resolve(legacy + ".1.bak")), "leftover legacy file replaced the previous conversion or backup");
        RecyclingRates.load(plugin);
        check(saved.equals(Files.readString(file)), "a restart rewrote the unified settings");

        Files.write(file, base);
        RecyclingRates.load(plugin);
        merged = YamlConfiguration.loadConfiguration(file.toFile());
        check(merged.getInt("enchantments.total-levels.cap") == 3 && merged.getInt("enchantments.distinct.cap") == 12
                && merged.getInt("gear.materials.leather.GOLD_NUGGET") == 1 && Files.notExists(legacy), "rates-only upgrade lost prices or defaults");
        Files.delete(file);
        Files.write(legacy, extra);
        var bonusOnly = YamlConfiguration.loadConfiguration(legacy.toFile());
        bonusOnly.set("gear.materials", Map.of());
        bonusOnly.set("gear.per-enchantment", Map.of());
        bonusOnly.set("gear.max-enchantments", 0);
        bonusOnly.set("bonus-loot.enabled", false);
        bonusOnly.set("bonus-loot.tables", Map.of());
        bonusOnly.save(legacy.toFile());
        RecyclingRates.load(plugin);
        merged = YamlConfiguration.loadConfiguration(file.toFile());
        check(merged.getInt("enchantments.total-levels.payout.GOLD_NUGGET") == 2 && merged.getInt("enchantments.distinct.cap") == 0
                && merged.getConfigurationSection("enchantments.distinct.payout").getKeys(false).isEmpty()
                && merged.getConfigurationSection("gear.materials").getKeys(false).isEmpty()
                && !merged.getBoolean("bonus-loot.enabled") && merged.getConfigurationSection("bonus-loot.tables").getKeys(false).isEmpty()
                && Files.notExists(legacy), "bonus-only upgrade lost empty or disabled settings");
        System.out.println("PASS actual RC13 custom prices and rolls, documented migration, exact backups, validation and publication retries, isolated legacy inputs");
    }

    public static void main(String[] args) throws Exception {
        new BoardWorld();
        var plugin = new MarkAndMantle();
        switch (args[0]) {
            case "fresh" -> fresh(plugin);
            case "seed-rc13" -> seedRc13(plugin);
            case "upgrade" -> upgrade(plugin);
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
