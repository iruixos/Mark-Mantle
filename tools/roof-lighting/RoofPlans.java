package com.iruixos.markandmantle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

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
                        if (data.getMaterial().isAir()) continue;
                        int u = point.x() * across.x() + point.z() * across.z();
                        int v = point.x() * inward.x() + point.z() * inward.z();
                        int y = point.y() - FLOOR;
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
