package com.iruixos.markandmantle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemType;

import static com.iruixos.markandmantle.FixtureServer.*;

final class LootRecoveryCheck {
    private static final Path LIVE = Path.of("equipment-loot.yml");
    private static final Path BACKUP = Path.of("equipment-loot.last-good.yml");
    private static final String COUNT = "pools.epic-netherite.items.netherite-helmet.enchantment-count";
    private static final String ROLLS = "equipment-rolls.single-target.A.guaranteed";

    private static void checkRolls(EquipmentLootConfig loaded, int expected) throws Exception {
        var field = BountyLoot.class.getDeclaredField("singleRolls");
        field.setAccessible(true);
        var rolls = (Map<?,?>) field.get(loaded.catalogue());
        check(((BountyLoot.Rolls) rolls.get(GuildData.Rank.A)).guaranteed() == expected, "effective A-rank rules");
    }

    // Visit each one-percent interval exactly once. Only the pool draw is fixed.
    static void checkSingleTargetWeights(BountyLoot catalogue, Map<String,Integer> expected) {
        var contract = new GuildData.Contract("Target", "Clue", org.bukkit.entity.EntityType.HUSK,
                List.of(), null, "test", List.of(), 1, 1);
        var counts = new HashMap<String,Integer>();
        for (int percent = 0; percent < 100; percent++) {
            double poolDraw = percent + 0.5;
            var random = new Random(percent) {
                boolean first = true;
                @Override public double nextDouble(double bound) {
                    if (!first) return super.nextDouble(bound);
                    first = false;
                    check(bound == 100, "rarity draw covers 100 percent");
                    return poolDraw;
                }
            };
            var items = catalogue.roll(GuildData.Rank.A, contract, random);
            check(items.size() == 1, "one guaranteed single-target reward");
            var name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(items.getFirst().getItemMeta().displayName());
            counts.merge(name.substring(1, name.indexOf(']')), 1, Integer::sum);
        }
        check(counts.equals(expected), "single-target A-rank rewards: " + counts);
    }

    private static void checkBalanceUpgrade(MarkAndMantle plugin, YamlConfiguration defaults) throws Exception {
        var legacy = new YamlConfiguration();
        legacy.loadFromString(defaults.saveToString());
        legacy.set("default-rank-weights-version", null);
        legacy.set("ranks.A.uncommon", 30.0);
        legacy.set("ranks.A.rare", 60);
        legacy.set("ranks.A.epic", 10);
        legacy.set("multi-target-ranks.A.rare", 55);
        legacy.set("multi-target-ranks.A.epic", 45);
        String previous = legacy.saveToString();
        Files.writeString(LIVE, previous);
        var updated = EquipmentLootConfig.load(plugin, null);
        check(updated.warning() == null && Files.mismatch(LIVE, BACKUP) == -1, "upgrade and snapshot legacy config");
        checkSingleTargetWeights(updated.catalogue(), Map.of("Uncommon", 15, "Rare", 70, "Epic", 15));
        var installed = new YamlConfiguration();
        installed.load(LIVE.toFile());
        check(installed.getInt("default-rank-weights-version") == 1 &&
                installed.getConfigurationSection("ranks.A").getValues(false).equals(Map.of("uncommon",15,"rare",70,"epic",15)),
                "stock A-rank table upgraded");
        check(installed.getConfigurationSection("multi-target-ranks.A").getValues(false).equals(Map.of("rare",55,"epic",45)),
                "custom pack odds preserved");

        legacy.set("ranks.A.rare", 50);
        legacy.set("ranks.A.epic", 20);
        legacy.save(LIVE.toFile());
        var customised = EquipmentLootConfig.load(plugin, null);
        check(customised.warning() == null, "custom config upgraded");
        checkSingleTargetWeights(customised.catalogue(), Map.of("Uncommon", 30, "Rare", 50, "Epic", 20));
        installed.load(LIVE.toFile());
        installed.set("ranks.A.rare", 60);
        installed.set("ranks.A.epic", 10);
        installed.save(LIVE.toFile());
        String restored = Files.readString(LIVE);
        var restarted = EquipmentLootConfig.load(plugin, null);
        check(restarted.warning() == null && Files.readString(LIVE).equals(restored), "operator edits survive restart");
        checkSingleTargetWeights(restarted.catalogue(), Map.of("Uncommon", 30, "Rare", 60, "Epic", 10));

        Files.writeString(LIVE, "pools: [");
        Files.writeString(BACKUP, previous);
        var recovered = EquipmentLootConfig.load(plugin, null);
        check(recovered.warning().contains(BACKUP.toString()) && Files.readString(BACKUP).equals(previous),
                "legacy snapshot upgraded only in memory");
        checkSingleTargetWeights(recovered.catalogue(), Map.of("Uncommon", 15, "Rare", 70, "Epic", 15));
    }

    private static void checkNotice(MarkAndMantle plugin, EquipmentLootConfig loaded, boolean op, int expected)
            throws Exception {
        var warning = MarkAndMantle.class.getDeclaredField("lootRecoveryWarning");
        warning.setAccessible(true);
        warning.set(plugin, loaded.warning());
        var messages = new ArrayList<Object>();
        Player player = stub(Player.class, (method,args) -> switch (method) {
            case "isOp" -> op;
            case "hasPermission" -> op && MarkAndMantle.ADMIN_PERMISSION.equals(args[0]);
            case "sendMessage" -> messages.add(args[0]);
            default -> unexpected(method);
        });
        var notify = MarkAndMantle.class.getDeclaredMethod("warnOperatorAboutLoot", Player.class);
        notify.setAccessible(true);
        notify.invoke(plugin, player);
        check(messages.size() == expected, "operator warning delivery");
    }

    static void registerItems(YamlConfiguration config) throws Exception {
        var itemType = Material.class.getDeclaredField("itemType");
        itemType.setAccessible(true);
        for (String pool : config.getConfigurationSection("pools").getKeys(false)) {
            var items = config.getConfigurationSection("pools." + pool + ".items");
            for (String item : items.getKeys(false)) {
                var material = Material.valueOf(items.getString(item + ".material"));
                itemType.set(material, (Supplier<?>) () -> stub(ItemType.class, (op, params) ->
                        op.equals("createItemStack") ? new MilestoneCheck.Gear(material, (int) params[0]) : unexpected(op)));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        new BoardWorld();
        var plugin = new MarkAndMantle();
        plugin.saveResource("equipment-loot.yml", false);
        var config = new YamlConfiguration();
        config.load(LIVE.toFile());
        registerItems(config);
        checkBalanceUpgrade(plugin, config);
        Files.delete(BACKUP);
        int stock = config.getInt(ROLLS);
        Files.writeString(LIVE, "pools: [");
        var first = EquipmentLootConfig.load(plugin, null);
        check(first.warning().contains("bundled defaults") && Files.notExists(BACKUP), "first invalid install");
        checkRolls(first, stock);
        checkSingleTargetWeights(first.catalogue(), Map.of("Uncommon",15,"Rare",70,"Epic",15));
        config.set(ROLLS, 7);
        config.save(LIVE.toFile());
        String good = Files.readString(LIVE);
        var valid = EquipmentLootConfig.load(plugin, null);
        check(valid.warning() == null && Files.readString(BACKUP).equals(good), "validated custom catalogue recorded");
        config.set(COUNT, 99);
        config.save(LIVE.toFile());
        String broken = Files.readString(LIVE);
        var recovered = EquipmentLootConfig.load(plugin, null);
        check(recovered.warning().contains(COUNT) && recovered.warning().contains(BACKUP.toString()), "actionable warning");
        checkRolls(recovered, 7);
        checkNotice(plugin, recovered, true, 1);
        checkNotice(plugin, recovered, false, 0);
        check(Files.readString(LIVE).equals(broken) && Files.readString(BACKUP).equals(good), "both files preserved");
        Files.writeString(BACKUP, broken);
        var defaults = EquipmentLootConfig.load(plugin, null);
        check(defaults.warning().contains("bundled defaults"), "revalidated backup");
        checkRolls(defaults, stock);
        check(Files.readString(LIVE).equals(broken) && Files.readString(BACKUP).equals(broken), "no fallback written");
        Files.writeString(LIVE, good);
        var repaired = EquipmentLootConfig.load(plugin, null);
        check(repaired.warning() == null && Files.readString(BACKUP).equals(good), "repair refreshes backup");
        checkRolls(repaired, 7);
        checkNotice(plugin, repaired, true, 0);
        System.out.println("PASS A-rank reward odds, selective upgrade, equipment loot recovery, operator warnings and repair");
    }
}
