package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.*;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Banner;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Player;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import java.nio.file.*;
import java.util.*;

import static com.iruixos.markandmantle.FixtureServer.*;

/** Build halls using a pre-RC17 JAR and reopen their blocks, chunk markers and journals with the current plugin. */
public final class RoofUpgradeCheck {
    private final BoardWorld world;
    private final List<String> messages = new ArrayList<>();
    private final GuildData guild;
    private final MarkAndMantle plugin;
    private final Player builder;

    RoofUpgradeCheck(boolean previous) throws Exception {
        this(previous, new BoardWorld());
    }

    RoofUpgradeCheck(boolean previous, BoardWorld world) throws Exception {
        this.world = world;
        world.flatTerrain = true;
        if (!previous) readWorld();
        var profiles = new HashMap<String, Map<Rank, List<Contract>>>();
        for (var layout : HallLayout.values()) profiles.put(layout.defaultProfile, Map.of());
        guild = new GuildData(Path.of("roof-guild.yml"), profiles);
        plugin = WillowmereCheck.start(guild);
        if (Files.notExists(Path.of("config.yml"))) Files.writeString(Path.of("config.yml"), "{}\n");
        WillowmereCheck.field("lootCaches").set(plugin, new LootCaches(plugin, plugin.bountyStructures().protection()));
        builder = stub(Player.class, (method, args) -> switch (method) {
            case "getUniqueId" -> WillowmereCheck.OWNER;
            case "getWorld" -> world.world;
            case "getLocation" -> new Location(world.world, 0, 128, 0);
            case "getBoundingBox" -> new org.bukkit.util.BoundingBox(0, 128, 0, 0.6, 129.8, 0.6);
            case "isOnline", "hasPermission" -> true;
            case "sendMessage" -> messages.add(((TextComponent) args[0]).content());
            default -> unexpected(method);
        });
        world.players.add(builder);
    }

    void command(String args, String expected) {
        messages.clear();
        plugin.onCommand(builder, null, "mam", ("guildhall " + args).split(" "));
        check(messages.stream().anyMatch(m -> m.contains(expected)), args + " returned " + messages);
    }

    private static Point lamp(HallLayout layout) {
        return switch (layout) {
            case STONEWATCH -> new Point(-4, 11, 3);
            case RED_MESA -> new Point(-3, 6, 1);
            case FROSTLINE -> new Point(-2, 19, 8);
            case TIDEGLASS -> new Point(-2, 14, 4);
            case SUNSPIRE -> new Point(-11, 8, 6);
            case WILLOWMERE -> new Point(-7, 14, 18);
        };
    }

    private static Point currentLamp(HallLayout layout) {
        return switch (layout) {
            case STONEWATCH -> new Point(0, 19, 9);
            case RED_MESA -> new Point(-7, 17, 9);
            case TIDEGLASS -> new Point(-17, 25, 15);
            default -> lamp(layout);
        };
    }

    void build(boolean previous) throws Exception {
        for (var layout : HallLayout.values()) {
            var id = (previous ? "old-" : "new-") + layout.id;
            int x = 128 + layout.ordinal() * 64;
            int z = previous ? 128 : 512;
            if (layout == HallLayout.RED_MESA) z += 10; // The two desk posts straddle a chunk boundary.
            command("preview " + id + " south " + x + " " + z + " --layout " + layout.id,
                    "within two minutes");
            command("create " + id, "generated");
            var hall = guild.halls.get(id);
            HallRemoval.verifyRecord(Path.of("hall-blocks", id + ".dat.gz"), hall);
            var pos = hall.at(previous ? lamp(layout) : currentLamp(layout));
            if (previous) {
                var expected = plugin.getDescription().getVersion().equals("1.0.0-rc.3") ? Material.AIR : Material.LANTERN;
                check(world.block(pos).getType() == expected, "unexpected original roof at " + pos);
                world.block(pos).setBlockData(world.data(Material.GOLD_BLOCK), false);
            } else {
                check(world.block(pos).getType() == Material.LANTERN, "new hall missing lantern " + id);
                checkStyle(hall, false);
                var npc = world.villagers.getLast();
                checkReceptionist(npc, hall);
                check(Encounters.point(npc.getLocation()).equals(hall.at(layout.receptionist)), "new receptionist post " + id);
                float expectedYaw = layout == HallLayout.WILLOWMERE ? -90 : 0; // All six test builds face south.
                check(npc.getYaw() == expectedYaw && npc.getBodyYaw() == expectedYaw, "new receptionist direction " + id);
                npc.setVillagerType(Villager.Type.PLAINS);
                var ordinary = world.world.spawn(new Location(world.world, 4, 128, 4), Villager.class);
                ordinary.setVillagerType(Villager.Type.PLAINS);
                var load = new EntitiesLoadEvent(world.block(pos).getChunk(), List.of(npc, ordinary));
                for (var facing : HallBuilder.Facing.values()) {
                    var rotated = new Hall(hall.id(), hall.name(), hall.profile(), hall.world(), hall.x(), hall.floor(),
                            hall.z(), facing, layout);
                    guild.halls.put(id, rotated);
                    npc.setRotation(35, 0);
                    npc.setBodyYaw(35);
                    plugin.loadHallEntities(load);
                    plugin.loadHallEntities(load);
                    checkReceptionist(npc, rotated);
                    float yaw = layout != HallLayout.WILLOWMERE ? 35 : switch (facing) {
                        case SOUTH -> -90;
                        case WEST -> 0;
                        case NORTH -> 90;
                        case EAST -> -180;
                    };
                    check(npc.getYaw() == yaw && npc.getBodyYaw() == yaw, "loaded receptionist direction " + layout + "/" + facing);
                }
                guild.halls.put(id, hall);
                check(ordinary.getVillagerType() == Villager.Type.PLAINS, "untagged village resident restyled");
            }
        }
    }

    void saveOld() throws Exception {
        check(Set.of("1.0.0-rc.3", "1.0.0-rc.16").contains(plugin.getDescription().getVersion()), "expected a pre-RC17 writer");
        // These releases set the tag key in onEnable, outside the hall startup exercised by this fixture.
        var receptionistKey = MarkAndMantle.guildKey("receptionist");
        WillowmereCheck.field("receptionistKey").set(plugin, receptionistKey);
        build(true);
        // One occupied mount and one refitted backing in a pre-overhaul hall.
        var stone = guild.halls.get("old-stonewatch");
        world.block(stone.at(new Point(-5, 4, 0))).setType(Material.GOLD_BLOCK, false);
        world.block(stone.at(new Point(7, 1, 3))).setType(Material.DIAMOND_BLOCK, false);
        var mesa = guild.halls.get("old-red-mesa");
        var npc = world.villagers.stream().filter(v -> mesa.id().equals(v.getPersistentDataContainer()
                .get(receptionistKey, PersistentDataType.STRING))).findFirst().orElseThrow();
        var at = npc.getLocation();
        Files.writeString(Path.of("mesa-receptionist.tsv"), String.join("\t", mesa.id(), Double.toString(at.getX()),
                Double.toString(at.getY()), Double.toString(at.getZ())));
        var gap = world.block(mesa.at(new Point(-9, 6, 6)));
        check(gap.getType() == Material.LANTERN, "missing original Red Mesa light");
        gap.setBlockData(world.data(Material.AIR), false);
        var tags = gap.getChunk().getPersistentDataContainer();
        var roofKey = MarkAndMantle.guildKey("red_mesa_roof/" + mesa.id() + "/5_6");
        if (plugin.getDescription().getVersion().equals("1.0.0-rc.3")) check(tags.has(roofKey), "missing RC3 roof migration marker");
        tags.remove(roofKey);
        try (var out = Files.newBufferedWriter(Path.of("blocks.tsv"))) {
            for (var entry : world.cells.entrySet()) {
                var p = entry.getKey();
                var shape = entry.getValue().shape;
                if (shape.getMaterial() == (p.y() < 128 ? Material.DIRT : Material.AIR)) continue;
                out.write(p.x() + "\t" + p.y() + "\t" + p.z() + "\t" + shape.getAsString() + "\n");
            }
        }
        try (var out = Files.newBufferedWriter(Path.of("markers.tsv"))) {
            for (var entry : world.chunkTags.entrySet()) {
                for (var marker : entry.getValue().getKeys())
                    out.write(entry.getKey() + "\t" + marker + "\t" + entry.getValue().get(marker, PersistentDataType.BYTE) + "\n");
            }
        }
    }

    void readWorld() throws Exception {
        for (String row : Files.readAllLines(Path.of("blocks.tsv"))) {
            var f = row.split("\t");
            var p = new Point(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]));
            world.cells.put(p, world.new Cell(Bukkit.createBlockData(f[3])));
        }
        for (String row : Files.readAllLines(Path.of("markers.tsv"))) {
            var f = row.split("\t");
            var tags = world.chunkTags.computeIfAbsent(Long.parseLong(f[0]), unused -> BoardWorld.tags());
            tags.set(NamespacedKey.fromString(f[1]), PersistentDataType.BYTE, Byte.parseByte(f[2]));
        }
    }

    void verifyOld() throws Exception {
        check(guild.halls.size() == HallLayout.values().length, "missing older halls");
        int upgrades = 0;
        for (var hall : guild.halls.values()) upgrades += checkStyle(hall, true);
        check(world.writes == upgrades, "unexpected writes on upgrade: " + world.writes + ", expected " + upgrades);
        var chunks = new HashMap<Long, Point>();
        for (var p : world.cells.keySet()) chunks.put(WillowmereCheck.chunkKey(p), p);
        for (var p : chunks.values()) WillowmereCheck.load(plugin, world, p);
        check(world.writes == upgrades && world.saves == 0 && world.delayed.isEmpty() && world.fromWorker.isEmpty(),
                "repeat chunk load wrote blocks or scheduled a repair");
        for (var hall : guild.halls.values())
            check(world.block(hall.at(lamp(hall.layout()))).getType() == Material.GOLD_BLOCK, hall.id());
        var gap = guild.halls.get("old-red-mesa").at(new Point(-9, 6, 6));
        check(world.block(gap).getType().isAir(), "player's missing Red Mesa lantern was replaced");
        System.out.println("PASS six older halls gained their interior and exterior crests and accents; custom mounts, roofs and repeat loads verified");
        checkSavedReceptionist();
    }

    private void checkSavedReceptionist() throws Exception {
        var saved = Files.readString(Path.of("mesa-receptionist.tsv")).split("\t");
        var mesa = guild.halls.get(saved[0]);
        var from = new Location(world.world, Double.parseDouble(saved[1]), Double.parseDouble(saved[2]),
                Double.parseDouble(saved[3]), 37, 5);
        var desk = mesa.at(new Point(0, 1, 10));
        var target = Encounters.pointLocation(world.world, desk);
        check(from.distanceSquared(target) == 1 && (from.getBlockZ() >> 4) != (desk.z() >> 4), "adjacent desk across chunk boundary");
        var tag = MarkAndMantle.guildKey("receptionist");
        var npc = world.world.spawn(from, Villager.class);
        npc.getPersistentDataContainer().set(tag, PersistentDataType.STRING, mesa.id());
        npc.setBodyYaw(24);
        var ordinary = world.world.spawn(from, Villager.class);
        var custom = world.world.spawn(from.clone().add(1, 0, 0), Villager.class);
        custom.getPersistentDataContainer().set(tag, PersistentDataType.STRING, mesa.id());
        var load = new EntitiesLoadEvent(world.block(Encounters.point(from)).getChunk(), List.of(npc, ordinary, custom));
        var feet = world.block(desk);
        var original = feet.getBlockData();
        feet.setType(Material.BARREL, false);
        plugin.loadHallEntities(load);
        check(npc.getLocation().equals(from) && feet.getType() == Material.BARREL, "occupied counter post");
        feet.setBlockData(original, false);
        int before = world.villagerTeleports;
        plugin.loadHallEntities(load);
        plugin.loadHallEntities(load);
        check(world.villagerTeleports == before + 1 && npc.getLocation().distanceSquared(target) == 0,
                "saved receptionist moves exactly once");
        check(npc.getYaw() == 37 && npc.getLocation().getPitch() == 5 && npc.getBodyYaw() == 24, "saved receptionist facing");
        check(ordinary.getLocation().equals(from) && custom.getLocation().equals(from.clone().add(1, 0, 0)),
                "ordinary villager or custom post moved");
        System.out.println("PASS saved Red Mesa receptionist moved one block behind the counter, preserving heading across a chunk boundary");
    }

    private int checkStyle(Hall hall, boolean upgraded) {
        var style = hall.layout().style;
        int installed = 0;
        for (var fixture : style.fixtures) {
            var point = hall.at(fixture.position());
            var block = world.block(point);
            if (upgraded && hall.layout() == HallLayout.STONEWATCH) {
                if (fixture.position().equals(new Point(-5, 4, 0))) {
                    check(block.getType() == Material.GOLD_BLOCK, "player-owned mount overwritten");
                    continue;
                }
                if (fixture.position().equals(new Point(7, 2, 3))) {
                    check(block.getType().isAir(), "plant placed on a replacement backing");
                    continue;
                }
            }
            check(block.getBlockData().equals(fixture.blockData(hall.facing())), "missing " + fixture + " in " + hall.id());
            if (fixture.material() == style.banner) {
                var layers = ((Banner) block.getState()).getPatterns();
                check(layers.size() >= 2 && layers.equals(style.patterns()), "missing crest in " + hall.id());
            }
            installed++;
        }
        for (var stock : style.stockStandards()) {
            var block = world.block(hall.at(stock.position()));
            check(block.getBlockData().equals(stock.blockData(hall.facing()))
                    && ((Banner) block.getState()).getPatterns().equals(style.patterns()), "plain stock standard in " + hall.id());
            installed++;
        }
        for (Rank rank : Rank.values()) {
            var sign = hall.rankSign(rank);
            if (hall.stonewatchBoards()) {
                var standards = switch (rank) {
                    case D, C -> List.of(new Point(sign.x(), sign.y() + 2, sign.z()));
                    case B -> List.of(hall.at(new Point(-9,7,14)));
                    case A -> List.of(hall.at(new Point(9,7,2)));
                    case S -> List.of(hall.at(new Point(-1,12,16)), hall.at(new Point(1,12,16)));
                };
                for (var point : standards)
                    check(world.block(point).getState() instanceof Banner flag && flag.getPatterns().isEmpty(),
                            "missing or decorated Stonewatch standard for " + rank);
                continue;
            }
            var banner = (Banner) world.block(new Point(sign.x(), sign.y() + 2, sign.z())).getState();
            check(banner.getPatterns().isEmpty(), "guild crest on rank " + rank);
        }
        return installed;
    }

    private static void checkReceptionist(Villager npc, Hall hall) {
        var expected = switch (hall.layout()) {
            case STONEWATCH -> Villager.Type.TAIGA;
            case RED_MESA -> Villager.Type.DESERT;
            case FROSTLINE -> Villager.Type.SNOW;
            case TIDEGLASS -> Villager.Type.JUNGLE;
            case SUNSPIRE -> Villager.Type.SAVANNA;
            case WILLOWMERE -> Villager.Type.SWAMP;
        };
        check(npc.getVillagerType() == expected && npc.getProfession() == Villager.Profession.LIBRARIAN, hall.id());
        check(hall.id().equals(npc.getPersistentDataContainer().get(MarkAndMantle.guildKey("receptionist"),
                PersistentDataType.STRING)), "lost receptionist identity");
    }

    private void checkSharedWall(Hall hall) {
        Point local = new Point(-5, 4, 0);
        Point cloth = hall.at(local);
        Point support = hall.at(new Point(-5, 4, 1));
        check(WillowmereCheck.chunkKey(cloth) != WillowmereCheck.chunkKey(support), "fixture needs a shared chunk edge");
        var block = world.block(cloth);
        var tags = block.getChunk().getPersistentDataContainer();
        var marker = HallStyle.marker(hall, local);
        tags.remove(marker);
        block.setType(Material.AIR, false);
        world.unloaded.add(WillowmereCheck.chunkKey(support));
        WillowmereCheck.load(plugin, world, cloth);
        check(block.getType().isAir() && !tags.has(marker), "unloaded banner backing");
        var frame = stub(org.bukkit.entity.ItemFrame.class, (method, args) -> method.equals("getBoundingBox")
                ? org.bukkit.util.BoundingBox.of(block) : unexpected(method));
        world.occupants.add(frame);
        WillowmereCheck.load(plugin, world, support);
        check(block.getType().isAir() && !tags.has(marker), "banner overlapped a player display");
        world.occupants.remove(frame);
        plugin.loadHallEntities(new EntitiesLoadEvent(block.getChunk(), List.of()));
        check(((Banner) block.getState()).getPatterns().equals(hall.layout().style.patterns()), "shared wall crest");
    }

    void extend() throws Exception {
        var recycling = new RecyclingHallUpgrade(world, guild, plugin);
        build(false);
        guild.halls.values().forEach(recycling::verify);
        var stone = guild.halls.get("new-stonewatch");
        checkSharedWall(stone);
        var changed = world.block(stone.at(currentLamp(stone.layout())));
        var original = world.block(stone.at(new Point(0, 19, 19)));
        var standards = stone.layout().style.standards(stone);
        var redyed = world.cell(standards.getFirst());
        redyed.patterns = redyed.patterns.reversed();
        check(original.getType() == Material.LANTERN, "missing untouched lantern");
        changed.setBlockData(world.data(Material.GOLD_BLOCK), false);
        command("remove " + stone.id(), "Removed");
        check(original.getType().isAir() && changed.getType() == Material.GOLD_BLOCK, "incorrect roof undo");
        check(world.block(standards.getFirst()).getType() == stone.layout().style.banner
                && world.block(standards.getLast()).getType().isAir(), "new hall banner undo");
        check(!guild.halls.containsKey(stone.id()), "removal did not finish");
        var removed = RecyclingStations.Spot.at(stone,0);
        check(removed.chest(world.world).getType().isAir() && removed.button(world.world).getType().isAir()
                && world.block(removed.sign()).getType().isAir(), "station undo");
        System.out.println("PASS six new recycling stations through guildhall preview/create; guildhall remove cleared the owned fixtures");
        System.out.println("PASS six new lit halls built on the upgraded registry; removal restored only matching roof edits");
        var old = guild.halls.get("old-stonewatch");
        var oldStandards = old.layout().style.standards(old);
        world.cell(oldStandards.get(1)).patterns = List.of();
        HallRemoval.undo(Path.of("hall-blocks", old.id() + ".dat.gz"), world.world, old, false);
        check(world.block(oldStandards.getFirst()).getType() == Material.GOLD_BLOCK
                && world.block(oldStandards.get(1)).getType() == old.layout().style.banner
                && world.block(oldStandards.getLast()).getType().isAir(), "retrofit banner undo");
        System.out.println("PASS all six librarian variants at creation and entity load; removal preserves player-edited banners");
    }

    public static void main(String[] args) throws Exception {
        var check = new RoofUpgradeCheck(args[0].equals("old"));
        switch (args[0]) {
            case "old" -> check.saveOld();
            case "reload" -> check.verifyOld();
            case "extend" -> { check.verifyOld(); check.extend(); }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
