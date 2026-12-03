package com.iruixos.markandmantle;

import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import static com.iruixos.markandmantle.GuildData.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import static com.iruixos.markandmantle.FixtureServer.check;

final class CatalogueCheck {
    public static void main(String[] args) throws Exception {
        var plugin = new MarkAndMantle();
        if (args.length > 0 && args[0].equals("debug")) {
            debug(plugin);
            return;
        }
        plugin.getConfig().load(Path.of("config.yml").toFile());
        var pools = ProfileContracts.load(plugin);
        if (args.length > 0 && args[0].equals("balance")) checkBalance(pools);
        int count = pools.values().stream().flatMap(ranks -> ranks.values().stream()).mapToInt(List::size).sum();
        System.out.println("Loaded " + count + " contracts.");
    }

    private static void checkBalance(Map<String, Map<Rank, List<Contract>>> pools) {
        int count = 0;
        for (var ranks : pools.values()) {
            for (var contract : ranks.get(Rank.A)) {
                count++;
                var issued = new YamlConfiguration();
                contract.write(issued);
                check(contract.armouredReinforcements() && Contract.read(issued).equals(contract), "issued A-rank round trip");
                double hp = contract.combat().healthFor(Rank.A);
                check(contract.pack() ? hp == 52 || hp == 69 : hp >= 67 && hp <= 73, contract.id());
                for (var member : contract.members()) {
                    var spec = new YamlConfiguration();
                    member.combat().write(spec);
                    var kit = spec.getConfigurationSection("combat.equipment");
                    for (String piece : List.of("helmet","chestplate","leggings","boots")) {
                        check(("DIAMOND_" + piece.toUpperCase(java.util.Locale.ROOT)).equals(kit.getString(piece+".material")), contract.id());
                    }
                    check(kit.getInt("chestplate.enchantments.minecraft:protection") == 1, contract.id());
                    check(kit.getInt("boots.enchantments.minecraft:feather_falling") == 1, contract.id());
                    String weapon = kit.getString("main-hand.material");
                    boolean weaponMatches = switch (member.mob()) {
                        case SKELETON, STRAY -> weapon.equals("BOW") && kit.getInt("main-hand.enchantments.minecraft:power") == 2;
                        case PILLAGER -> weapon.equals("CROSSBOW") && kit.getInt("main-hand.enchantments.minecraft:quick_charge") == 1;
                        default -> List.of("DIAMOND_SWORD","DIAMOND_AXE").contains(weapon) && kit.getInt("main-hand.enchantments.minecraft:sharpness") == 1;
                    };
                    check(weaponMatches && member.combat().attackDamageFor(Rank.A) <= 9, member.name());
                }
            }
        }
        var legacy = new YamlConfiguration();
        legacy.set("name","Legacy hunt"); legacy.set("clue","Tracks"); legacy.set("mob","HUSK");
        legacy.set("rewards",List.of("EMERALD 1"));
        var old = Contract.read(legacy);
        check(!old.armouredReinforcements() && old.combat().healthFor(Rank.A) == 65
                && old.combat().attackDamageFor(Rank.A) == 8 && old.combat().equipment().isEmpty(), "pre-RC22 defaults");
        check(!Contract.read(legacy,"test",Rank.S).armouredReinforcements(), "other ranks keep their waves");
        legacy.set("mob", "WOLF");
        var wolf = new YamlConfiguration();
        Contract.read(legacy, "test", Rank.A).write(wolf);
        var slots = wolf.getConfigurationSection("combat.equipment");
        check(slots.getKeys(false).stream().allMatch(slot -> "AIR".equals(slots.getString(slot+".material"))), "wolf loadout");
        var wave = new YamlConfiguration();
        CombatLoadout.ironReinforcement().write(wave);
        check(wave.getDouble("combat.health") == 24 && wave.getDouble("combat.attack-damage") == 3.5, "helper stats");
        var equipment = wave.getConfigurationSection("combat.equipment");
        for (String slot : List.of("helmet","chestplate","leggings","boots","main-hand")) {
            String material = slot.equals("main-hand") ? "IRON_SWORD" : "IRON_" + slot.toUpperCase(java.util.Locale.ROOT);
            check(equipment.getConfigurationSection(slot).getValues(false).equals(Map.of("material",material)), "plain iron helper " + slot);
        }
        System.out.println("PASS " + count + " A-rank contracts, marked escorts, weapon roles and issued snapshots");
    }

    private static void debug(MarkAndMantle plugin) throws Exception {
        var server = new FixtureServer();
        var console = new ArrayList<String>();
        var op = new ArrayList<String>();
        var visitor = new ArrayList<String>();
        for (boolean isOp : List.of(false, true)) {
            server.players.put(UUID.randomUUID(), FixtureServer.stub(Player.class, (method, args) -> switch (method) {
                case "isOp" -> isOp;
                case "sendMessage" -> (isOp ? op : visitor).add(args[0].toString());
                default -> FixtureServer.unexpected(method);
            }));
        }
        var log = plugin.getLogger();
        log.addHandler(new Handler() {
            public void publish(LogRecord record) { if (record.getMessage().startsWith("[Structure Debug]")) console.add(record.getMessage()); }
            public void flush() {}
            public void close() {}
        });
        var guild = new GuildData(Path.of("guild-state.yml"), Map.of());
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        String key = "bounties.structures.debug.";
        for (Boolean[] pair : new Boolean[][]{{null,null},{false,false},{true,false},{false,true},{true,true}}) {
            console.clear(); op.clear(); visitor.clear();
            plugin.getConfig().set(key + "console", pair[0]);
            plugin.getConfig().set(key + "operators", pair[1]);
            new BountyStructures(plugin, guild).start();
            check(console.size() == (Boolean.TRUE.equals(pair[0]) ? 1 : 0), "console default/override");
            check(op.size() == (Boolean.TRUE.equals(pair[1]) ? 1 : 0) && visitor.isEmpty(), "operator default/override");
        }
        System.out.println("PASS missing debug keys and independent opt-ins for console and operator chat");
    }
}
