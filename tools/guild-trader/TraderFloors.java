package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import org.bukkit.Material;

public class TraderFloors {
    public static void main(String[] args) throws Exception {
        var world = new BoardWorld();
        world.flatTerrain = true;
        for (var layout : HallLayout.values()) for (var facing : HallBuilder.Facing.values()) {
            var site = new HallBuilder.Site(layout.id, layout.id, layout.defaultProfile, world.world, -17, 31, facing, 128, layout);
            var plan = HallBuilder.plan(site, 3);
            var hall = plan.hall();
            Point post = hall.at(layout.trader);
            var floor = plan.edits().get(new Point(post.x(), post.y() - 1, post.z()));
            if (floor == null || !floor.isFaceSturdy(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockSupport.CENTER)) {
                throw new AssertionError(layout + " floor");
            }
            if (!layout.traderArea(layout.trader.x(), layout.trader.z())) throw new AssertionError(layout + " post outside area");
            for (int y = post.y(); y <= post.y() + 1; y++) {
                var block = plan.edits().get(new Point(post.x(), y, post.z()));
                if (block != null && !block.getMaterial().isAir()) throw new AssertionError(layout + " headroom");
            }
            for (var rank : GuildData.Rank.values()) if (post.equals(hall.lectern(rank))) throw new AssertionError("lectern");
            for (int i = 0; i < 3; i++) if (post.equals(RecyclingStations.Spot.at(hall, i).chest())) throw new AssertionError("recycler");
            if (post.equals(hall.at(layout.receptionist))) throw new AssertionError("receptionist");
            switch (layout) {
                case RED_MESA -> {
                    if (!layout.trader.equals(new Point(-12, 1, 16))
                            || plan.edits().get(hall.at(new Point(-13, 2, 16))).getMaterial() != Material.YELLOW_STAINED_GLASS
                            || plan.edits().get(hall.at(new Point(-2, 1, 16))).getMaterial() != Material.ACACIA_DOOR
                            || layout.traderArea(-1, 17)) throw new AssertionError("Meeting Room window and entrance");
                    if (!layout.receptionist.equals(new Point(0, 1, 10))
                            || plan.edits().get(hall.at(new Point(0, 1, 9))).getMaterial() != Material.BARREL)
                        throw new AssertionError("Red Mesa front counter");
                    for (int y = 1; y <= 2; y++) {
                        var space = plan.edits().get(hall.at(new Point(0, y, 10)));
                        if (space != null && !space.getMaterial().isAir()) throw new AssertionError("blocked receptionist");
                    }
                }
                case FROSTLINE -> {
                    if (!layout.trader.equals(new Point(4, -11, 7)) || plan.edits().get(hall.at(new Point(5, -11, 7)))
                            .getMaterial() != Material.CYAN_BED || layout.traderArea(1, 7)) throw new AssertionError("Private Room II");
                }
                case TIDEGLASS -> {
                    if (!layout.trader.equals(new Point(-5, 7, 15)) || plan.edits().get(hall.at(new Point(-14, 19, 15)))
                            .getMaterial() != Material.SEA_LANTERN) throw new AssertionError("lighthouse deck");
                }
                case SUNSPIRE -> {
                    if (!layout.trader.equals(new Point(3, 1, 6)) || plan.edits().get(hall.at(new Point(3, 2, 5)))
                            .getMaterial() != Material.POTTED_ACACIA_SAPLING) throw new AssertionError("entrance planter");
                }
                case STONEWATCH -> { if (!layout.trader.equals(new Point(6, 1, 4))) throw new AssertionError("Stonewatch moved"); }
                case WILLOWMERE -> { if (!layout.trader.equals(new Point(3, 1, 4))) throw new AssertionError("Willowmere moved"); }
            }
        }
        System.out.println("PASS clear trader posts in all six hall layouts and all four rotations");
    }
}
