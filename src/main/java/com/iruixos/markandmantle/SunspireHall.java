package com.iruixos.markandmantle;

import com.iruixos.markandmantle.HallBuilder.PlanBuilder;
import com.iruixos.markandmantle.GuildData.Point;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;

final class SunspireHall {
    static final List<HallFixture> RECEPTION_BANNERS = List.of(
            new HallFixture(new Point(-2, 4, 20), Material.ORANGE_WALL_BANNER, BlockFace.NORTH, Material.WHITE_TERRACOTTA),
            new HallFixture(new Point(2, 4, 20), Material.ORANGE_WALL_BANNER, BlockFace.NORTH, Material.WHITE_TERRACOTTA));

    private SunspireHall() {}

    static boolean foundation(int u, int v) {
        int width = Math.abs(u);
        return v >= 1 && v <= 2 && width <= 4
                || v == 3 && width <= 8
                || v >= 4 && v <= 19 && width <= 12
                || v >= 20 && v <= 21 && width <= 6;
    }

    static void build(PlanBuilder b) {
        paveCourt(b);
        sunGate(b);
        for (int side : new int[]{-1, 1}) {
            contractWing(b, side);
            colonnade(b, side);
        }
        furnishWings(b);
        audiencePorch(b);
    }

    private static void paveCourt(PlanBuilder b) {
        for (int v = 1; v <= 21; v++) {
            for (int u = -12; u <= 12; u++) {
                if (!foundation(u, v)) {
                    continue;
                }
                Material floor = Material.CUT_SANDSTONE;
                if (Math.abs(u) >= 7 && v >= 5 && v <= 19 || Math.abs(u) <= 6 && v >= 17) {
                    floor = Material.ACACIA_PLANKS;
                } else if (Math.abs(u) == 4 || v == 4) {
                    floor = Material.TERRACOTTA;
                }
                // A compass rose inlaid around the guild sunlight gauge.
                int radius = Math.abs(u) + Math.abs(v - 11);
                if (radius == 3) {
                    floor = Material.ORANGE_TERRACOTTA;
                } else if (radius < 3) {
                    floor = u == 0 || v == 11 ? Material.YELLOW_TERRACOTTA : Material.WHITE_TERRACOTTA;
                }
                b.put(u, 0, v, floor);
            }
        }
        b.put(0, 1, 11, Material.CHISELED_SANDSTONE);
        b.put(0, 2, 11, Material.DAYLIGHT_DETECTOR);
        for (int u = -2; u <= 2; u++) {
            b.directional(u, 0, 0, Material.SANDSTONE_STAIRS, 0, 1);
        }
    }

    private static void sunGate(PlanBuilder b) {
        // Two tapering mudbrick pylons carry a gilded sun disc over the portal.
        for (int side : new int[]{-1, 1}) {
            for (int v = 1; v <= 2; v++) {
                for (int y = 1; y <= 5; y++) {
                    b.put(side * 3, y, v, y == 4 ? Material.RED_TERRACOTTA : Material.MUD_BRICKS);
                    if (y <= 3) {
                        b.put(side * 4, y, v, Material.PACKED_MUD);
                    }
                }
            }
            b.put(side * 3, 6, 1, Material.CUT_SANDSTONE);
            b.lantern(side * 3, 7, 1, false);
        }
        for (int u = -2; u <= 2; u++) {
            b.put(u, 4, 1, Material.STRIPPED_ACACIA_WOOD);
            b.put(u, 5, 1, Material.CUT_SANDSTONE);
        }
        for (int y = 6; y <= 8; y++) {
            for (int u = -1; u <= 1; u++) {
                if (u == 0 || y == 7) {
                    b.put(u, y, 1, u == 0 && y == 7 ? Material.GOLD_BLOCK : Material.YELLOW_TERRACOTTA);
                }
            }
        }
        b.directional(0, 4, 0, Material.ACACIA_WALL_SIGN, 0, -1);
    }

    private static void contractWing(PlanBuilder b, int side) {
        for (int v = 5; v <= 19; v++) {
            for (int x = 7; x <= 12; x++) {
                boolean end = v == 5 || v == 19;
                boolean outside = x == 12;
                boolean arcade = x == 7;
                boolean partition = v == 13;
                if (!end && !outside && !arcade && !partition) {
                    continue;
                }
                boolean passage = arcade && (v == 8 || v == 9 || v == 15 || v == 16)
                        || partition && (x == 9 || x == 10);
                boolean clerestory = outside && (v == 6 || v == 10 || v == 14 || v == 18)
                        || end && (x == 9 || x == 10);
                for (int y = 1; y <= 4; y++) {
                    if (passage && y <= 3) {
                        continue;
                    }
                    Material wall = y == 1 ? Material.MUD_BRICKS : Material.WHITE_TERRACOTTA;
                    if (y == 4 || (end || partition) && (arcade || outside)) {
                        wall = Material.STRIPPED_ACACIA_WOOD;
                    } else if (clerestory && y == 3) {
                        wall = Material.YELLOW_STAINED_GLASS;
                    }
                    b.put(side * x, y, v, wall);
                }
            }
        }
        // Successive inset courses make the thatch roofs hip at both ends.
        for (int tier = 0; tier <= 3; tier++) {
            for (int x = 6 + tier; x <= 13 - tier; x++) {
                for (int v = 4 + tier; v <= 20 - tier; v++) {
                    b.put(side * x, 5 + tier, v, tier == 3 ? Material.ACACIA_PLANKS : Material.HAY_BLOCK);
                }
            }
        }
        b.lantern(side * 9, 4, 8, true);
        b.lantern(side * 9, 4, 16, true);
    }

    private static void colonnade(PlanBuilder b, int side) {
        for (int v = 5; v <= 19; v++) {
            for (int x = 4; x <= 6; x++) {
                Material cloth = v % 4 == 0 ? Material.YELLOW_WOOL : Material.WHITE_WOOL;
                b.put(side * x, 4, v, x == 4 ? Material.ACACIA_PLANKS : cloth);
            }
        }
        for (int v : new int[]{5, 13, 19}) {
            b.put(side * 4, 1, v, Material.CHISELED_SANDSTONE);
            b.put(side * 4, 2, v, Material.STRIPPED_ACACIA_LOG);
            b.put(side * 4, 3, v, Material.STRIPPED_ACACIA_LOG);
        }
        b.lantern(side * 5, 3, 7, true);
        b.lantern(side * 5, 3, 15, true);
        b.directional(side * 6, 1, 11, Material.ACACIA_STAIRS, side, 0);
        b.directional(side * 6, 1, 12, Material.ACACIA_STAIRS, side, 0);
        b.put(side * 3, 1, 5, Material.CUT_SANDSTONE);
        b.put(side * 3, 2, 5, Material.POTTED_ACACIA_SAPLING);
    }

    private static void furnishWings(PlanBuilder b) {
        // West wing: route maps by the gate, then a provisioners' store.
        b.put(-8, 1, 6, Material.CARTOGRAPHY_TABLE);
        b.put(-9, 1, 6, Material.BOOKSHELF);
        b.put(-10, 1, 6, Material.BOOKSHELF);
        b.put(-11, 1, 6, Material.BOOKSHELF);
        b.put(-11, 2, 6, Material.BOOKSHELF);
        b.lantern(-9, 2, 6, false);
        b.put(-8, 1, 18, Material.BARREL);
        b.put(-9, 1, 18, Material.HAY_BLOCK);
        b.put(-10, 1, 18, Material.BARREL);
        b.put(-10, 2, 18, Material.MELON);

        // East wing: armour repair stations and a pair of expedition trophies.
        b.put(8, 1, 6, Material.SMITHING_TABLE);
        b.directional(9, 1, 6, Material.ANVIL, 1, 0);
        b.directional(10, 1, 6, Material.BLAST_FURNACE, 0, 1);
        b.put(11, 1, 6, Material.BARREL);
        b.put(8, 1, 18, Material.CHISELED_SANDSTONE);
        b.put(8, 2, 18, Material.SKELETON_SKULL);
        b.put(10, 1, 18, Material.CHISELED_SANDSTONE);
        b.put(10, 2, 18, Material.CREEPER_HEAD);
        b.put(11, 1, 18, Material.CUT_SANDSTONE);
        b.lantern(11, 2, 18, false);
    }

    private static void audiencePorch(PlanBuilder b) {
        for (int u = -6; u <= 6; u++) {
            for (int y = 1; y <= 5; y++) {
                Material material = y == 1 ? Material.MUD_BRICKS : Material.WHITE_TERRACOTTA;
                if (u % 3 == 0 || y == 5) {
                    material = Material.STRIPPED_ACACIA_WOOD;
                }
                b.put(u, y, 21, material);
            }
        }
        // Open-sided dais; staff can walk around either end of the counter.
        for (int u = -1; u <= 1; u++) {
            b.put(u, 1, 19, Material.ACACIA_PLANKS);
        }
        b.lantern(-1, 2, 19, false);
        b.directional(0, 3, 20, Material.ACACIA_WALL_SIGN, 0, -1);
        for (int side : new int[]{-1, 1}) {
            for (int y = 1; y <= 5; y++) {
                b.put(side * 3, y, 17, y == 1 ? Material.CHISELED_SANDSTONE : Material.STRIPPED_ACACIA_LOG);
            }
            b.put(side * 5, 1, 20, Material.BOOKSHELF);
            b.put(side * 5, 2, 20, Material.POTTED_DEAD_BUSH);
        }
        RECEPTION_BANNERS.forEach(b::fixture);
        for (int tier = 0; tier <= 2; tier++) {
            for (int u = -6 + tier; u <= 6 - tier; u++) {
                for (int v = 16 + tier; v <= 22 - tier; v++) {
                    b.put(u, 6 + tier, v, tier == 0 ? Material.ACACIA_PLANKS : Material.HAY_BLOCK);
                }
            }
        }
        // Finial at the crown of the audience pavilion, visible above the wing ridges.
        b.put(0, 9, 19, Material.CHISELED_SANDSTONE);
        b.put(0, 10, 19, Material.GOLD_BLOCK);
    }
}
