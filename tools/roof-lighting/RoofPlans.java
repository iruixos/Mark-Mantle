package com.iruixos.markandmantle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import com.iruixos.markandmantle.GuildData.Rank;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.persistence.PersistentDataType;

import static com.iruixos.markandmantle.HallBuilder.Facing;

/** Export the public commands' placement plan in world orientation from a flat, empty site. */
public final class RoofPlans {
    private static final int FLOOR = 128;

    // Include exterior decks under eaves and every stepped roof course. Exclude enclosed rooms.
    private static int lowestRoof(HallLayout layout, int u, int v) {
        return switch (layout) {
            case STONEWATCH -> Math.abs(u) <= 2 && v == 0 ? 5 : 7 + (11 - Math.abs(u)) / 2;
            case RED_MESA -> Math.abs(u) <= 3 && v >= 7 && v <= 13 ? 8 : 5;
            case FROSTLINE -> Math.abs(u) == 8 ? 4 : 18;
            case TIDEGLASS -> Math.abs(u) <= 6 && v >= 4 && v <= 11 ? 11 : 6;
            case SUNSPIRE -> v <= 2 ? 3 : 4;
            case WILLOWMERE -> Math.abs(u) <= 10 && v >= 16 && v <= 23 ? 10 : 5;
        };
    }

    public static void main(String[] args) throws Exception {
        var world = new BoardWorld();
        world.flatTerrain = true;
        for (var layout : HallLayout.values()) {
            for (var facing : Facing.values()) {
                var site = new HallBuilder.Site(layout.id, layout.id, layout.defaultProfile, world.world,
                        0, 0, facing, FLOOR, layout);
                var plan = HallBuilder.plan(site, 3);
                checkDecor(plan);
                if (layout == HallLayout.STONEWATCH) legacyRankSigns(new BoardWorld(),plan);
                if (args.length > 1) try (var mounts = Files.newBufferedWriter(Path.of(args[1],layout.id+"_"+facing+".tsv"))) {
                    for (int i=0;i<3;i++) {
                        var s=RecyclingStations.Spot.at(plan.hall(),i);
                        mounts.write(s.facing().name()+" "+s.chest().x()+" "+(s.chest().y()-FLOOR)+" "+s.chest().z()
                                +" "+s.sign().x()+" "+(s.sign().y()-FLOOR)+" "+s.sign().z()+"\n");
                    }
                }
                var across = facing.point(0, 0, 0, 1, 0, 0);
                var inward = facing.point(0, 0, 0, 0, 0, 1);
                try (var out = Files.newBufferedWriter(Path.of(args[0], layout.id + "_" + facing + ".tsv"))) {
                    for (var edit : plan.edits().entrySet()) {
                        var point = edit.getKey();
                        var data = edit.getValue();
                        if (data.getMaterial().isAir() && point.y() >= FLOOR) continue;
                        int u = point.x() * across.x() + point.z() * across.z();
                        int v = point.x() * inward.x() + point.z() * inward.z();
                        int y = point.y() - FLOOR;
                        if (!data.getMaterial().isAir() && !layout.extent().contains(new GuildData.Point(u,y,v))) {
                            throw new AssertionError("Block outside declared hall dimensions " + layout + " " + facing + " " + point);
                        }
                        String shape = data.getAsString().toLowerCase(Locale.ROOT);
                        if (data instanceof org.bukkit.block.data.type.Door) {
                            shape = shape.replace("half=bottom", "half=lower").replace("half=top", "half=upper");
                        }
                        out.write(point.x() + "\t" + y + "\t" + point.z() + "\t" + shape + "\t"
                                + (y >= lowestRoof(layout, u, v)) + "\n");
                    }
                }
            }
        }
    }

    private static void legacyRankSigns(BoardWorld fixture, HallBuilder.Plan plan) {
        var hall = plan.hall().withBoardVersion(1);
        var rank = Rank.D;
        var point = hall.rankSign(rank);
        var destination = fixture.block(point);
        var old = destination.getRelative(BlockFace.UP);
        old.setBlockData(HallBuilder.blueprint(hall).get(point), false);
        Sign sign = (Sign) old.getState();
        HallBuilder.label(sign, java.util.List.of("", rank + "-Rank", "Bounties"));
        sign.getSide(Side.BACK).line(1,Component.text("Owner note"));
        sign.update(false,false);
        HallBuilder.lowerRankSign(fixture.world, hall, rank, box -> {
            throw new AssertionError("considered a player-edited rank sign for migration");
        });
        sign.getSide(Side.BACK).line(1,Component.empty());
        var key=MarkAndMantle.guildKey("other-plugin");
        sign.getPersistentDataContainer().set(key,PersistentDataType.STRING,"preserve");
        sign.update(false,false);
        HallBuilder.lowerRankSign(fixture.world, hall, rank, box -> {
            throw new AssertionError("considered a metadata-bearing sign for migration");
        });
        sign.getPersistentDataContainer().remove(key);
        sign.update(false,false);
        HallBuilder.lowerRankSign(fixture.world, hall, rank, box -> false);
        if (!destination.getType().isAir()) throw new AssertionError("ignored protected rank sign");
        HallBuilder.lowerRankSign(fixture.world, hall, rank, box -> {
            destination.setType(Material.DIAMOND_BLOCK,false);
            return true;
        });
        if (destination.getType()!=Material.DIAMOND_BLOCK || old.getType()!=Material.SPRUCE_WALL_SIGN)
            throw new AssertionError("sign overwrote a changed destination");
        destination.setType(Material.AIR,false);
        HallBuilder.lowerRankSign(fixture.world, hall, rank, box -> true);
        if (!old.getType().isAir() || !HallBoardUpdate.isBoardSign((Sign)destination.getState(),rank))
            throw new AssertionError("unchanged original sign did not move");
    }

    private static void checkDecor(HallBuilder.Plan plan) {
        var hall = plan.hall();
        var original = HallBuilder.blueprint(hall);
        for (var stock : hall.layout().style.stockStandards()) {
            var point = hall.at(stock.position());
            var shape = stock.blockData(hall.facing());
            if (!shape.equals(original.get(point)) || !shape.equals(plan.edits().get(point))) {
                throw new AssertionError("Stock standard changed shape or orientation at " + point);
            }
        }
        for (var fixture : hall.layout().style.fixtures) {
            var point = hall.at(fixture.position());
            var old = original.get(point);
            if (old != null && !old.getMaterial().isAir()) throw new AssertionError("Occupied decoration site " + hall + point);
            var shape = plan.edits().get(point);
            if (!fixture.blockData(hall.facing()).equals(shape)) throw new AssertionError("Decoration " + hall + point);
            var face = fixture.supportFace(hall.facing());
            var backing = new GuildData.Point(point.x() + face.getModX(), point.y() + face.getModY(), point.z() + face.getModZ());
            if (original.get(backing) == null || original.get(backing).getMaterial() != fixture.support()) {
                throw new AssertionError("Missing original support " + fixture + " in " + hall.layout() + " " + hall.facing());
            }
            if (fixture.material() == hall.layout().style.banner
                    && ((org.bukkit.block.data.Directional) shape).getFacing() != hall.facing().direction(0, -1)) {
                throw new AssertionError("Wall standard faces its backing at " + point);
            }
        }
    }
}
