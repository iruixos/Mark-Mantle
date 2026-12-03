package com.iruixos.markandmantle;

import com.iruixos.markandmantle.HallBuilder.PlanBuilder;
import org.bukkit.Material;

/** A harbour exchange with a covered landing, an aft signal gallery and a roof-deck pilot house. */
final class TideglassHall {
    private TideglassHall() {}

    static boolean foundation(int u, int v) {
        // The two ends of the wharf narrow towards the waterline.
        return v >= 1 && v <= 20 && Math.abs(u) <= switch (v) {
            case 1, 20 -> 6;
            case 2, 19 -> 8;
            default -> 10;
        };
    }

    static void build(PlanBuilder b) {
        wharf(b);
        exchange(b);
        signalStair(b);
        pilotHouse(b);
        beacon(b);
    }

    private static void wharf(PlanBuilder b) {
        for (int u = -2; u <= 2; u++) {
            b.directional(u, 0, 0, Material.PRISMARINE_BRICK_STAIRS, 0, 1);
        }
        for (int v = 1; v <= 20; v++) {
            for (int u = -10; u <= 10; u++) {
                if (!foundation(u, v)) {
                    continue;
                }
                boolean rim = !foundation(u + 1, v) || !foundation(u - 1, v)
                        || !foundation(u, v - 1) || !foundation(u, v + 1);
                b.put(u, 0, v, rim ? Material.PRISMARINE_BRICKS : Material.SPRUCE_PLANKS);
                boolean stairwell = (u == 5 || u == 6) && v >= 12 && v <= 17;
                if (!stairwell) {
                    b.put(u, 6, v, rim ? Material.DARK_PRISMARINE : Material.BIRCH_PLANKS);
                }
                if (rim) {
                    b.put(u, 7, v, Material.SMOOTH_SANDSTONE);
                }
            }
        }
        for (int u : new int[] {-6, -3, 3, 6}) {
            for (int y = 1; y <= 5; y++) {
                b.put(u, y, 1, y == 1 || y == 5 ? Material.PRISMARINE_BRICKS : Material.STRIPPED_SPRUCE_LOG);
            }
        }
        for (int u : new int[] {-4, 4}) {
            b.lantern(u, 5, 2, true);
        }
        for (int u : new int[] {-6, 6}) {
            b.lantern(u, 8, 1, false);
            b.lantern(u, 8, 20, false);
        }
        for (int u : new int[] {-10, 10}) {
            b.lantern(u, 8, 10, false);
        }
    }

    private static void exchange(PlanBuilder b) {
        for (int v = 4; v <= 18; v++) {
            for (int u = -10; u <= 10; u++) {
                boolean end = v == 4 || v == 18;
                if (!end && Math.abs(u) != 10) {
                    continue;
                }
                boolean post = end ? Math.abs(u) % 5 == 0 : (v - 4) % 4 == 0;
                boolean window = end ? Math.abs(u) >= 3 && Math.abs(u) <= 8 : (v - 4) % 4 != 0;
                for (int y = 1; y <= 5; y++) {
                    if (end && Math.abs(u) <= 1 && y <= 3) {
                        continue;
                    }
                    Material wall = Material.CALCITE;
                    if (post) {
                        wall = Material.STRIPPED_SPRUCE_LOG;
                    } else if (y == 1 || y == 5) {
                        wall = Material.PRISMARINE_BRICKS;
                    } else if (window && y <= 3) {
                        wall = Material.LIGHT_BLUE_STAINED_GLASS;
                    }
                    b.put(u, y, v, wall);
                }
            }
        }
        b.directional(0, 4, 3, Material.SPRUCE_WALL_SIGN, 0, -1);

        // A freestanding ticket counter leaves routes around both ends.
        for (int u = -1; u <= 1; u++) {
            b.put(u, 1, 9, Material.DARK_OAK_PLANKS);
            for (int y = 1; y <= 3; y++) {
                b.put(u, y, 12, y == 2 ? Material.BOOKSHELF : Material.STRIPPED_SPRUCE_LOG);
            }
        }
        b.lantern(-1, 2, 9, false);
        b.put(1, 2, 9, Material.FLOWER_POT);
        b.directional(0, 3, 11, Material.SPRUCE_WALL_SIGN, 0, -1);
        for (int v : new int[] {5, 8, 14}) {
            b.put(0, 0, v, Material.SEA_LANTERN);
        }
        for (int u : new int[] {-6, 6}) {
            b.lantern(u, 5, 8, true);
        }

        // The archive has an open two-block doorway at its inward end.
        for (int u = -9; u <= -4; u++) {
            for (int y = 1; y <= 4; y++) {
                b.put(u, y, 14, y == 4 ? Material.DARK_PRISMARINE : Material.BOOKSHELF);
            }
        }
        for (int v = 14; v <= 17; v++) {
            if (v == 15 || v == 16) {
                b.put(-3, 4, v, Material.DARK_PRISMARINE);
            } else {
                for (int y = 1; y <= 4; y++) {
                    b.put(-3, y, v, Material.STRIPPED_SPRUCE_LOG);
                }
            }
        }
        for (int u = -9; u <= -5; u++) {
            b.put(u, 1, 17, u == -7 ? Material.CARTOGRAPHY_TABLE : Material.BARREL);
        }
        b.lantern(-8, 2, 17, false);
        b.put(-5, 2, 17, Material.POTTED_FERN);
        b.put(8, 1, 16, Material.LOOM);
        b.put(8, 1, 17, Material.BARREL);
        b.lantern(8, 2, 17, false);
        b.put(8, 1, 12, Material.BARREL);
        b.put(8, 2, 12, Material.BARREL);
    }

    private static void signalStair(PlanBuilder b) {
        // A solid stringer under every tread avoids an inaccessible void beneath the stair.
        for (int v = 12; v <= 17; v++) {
            int rise = v - 11;
            for (int u = 5; u <= 6; u++) {
                for (int y = 1; y < rise; y++) {
                    b.put(u, y, v, Material.STRIPPED_SPRUCE_LOG);
                }
                b.directional(u, rise, v, Material.SPRUCE_STAIRS, 0, 1);
            }
            b.put(4, 7, v, Material.SMOOTH_SANDSTONE);
            b.put(7, 7, v, Material.SMOOTH_SANDSTONE);
        }
        for (int u = 4; u <= 7; u++) {
            b.put(u, 7, 11, Material.SMOOTH_SANDSTONE);
        }
    }

    private static void pilotHouse(PlanBuilder b) {
        for (int u = -6; u <= 6; u++) {
            for (int v = 4; v <= 11; v++) {
                boolean end = v == 4 || v == 11;
                if (!end && Math.abs(u) != 6) {
                    continue;
                }
                for (int y = 7; y <= 10; y++) {
                    if (v == 11 && Math.abs(u) <= 1 && y <= 9) {
                        continue;
                    }
                    boolean frame = end ? Math.abs(u) % 3 == 0 : v == 7;
                    Material wall = frame ? Material.STRIPPED_SPRUCE_LOG : Material.CALCITE;
                    if (!frame && (y == 8 || y == 9)) {
                        wall = Material.LIGHT_BLUE_STAINED_GLASS;
                    }
                    b.put(u, y, v, wall);
                }
                if (end) {
                    for (int y = 11; y < 11 + (7 - Math.abs(u)) / 2; y++) {
                        b.put(u, y, v, u == 0 ? Material.SEA_LANTERN : Material.CALCITE);
                    }
                }
            }
        }
        for (int u = -7; u <= 7; u++) {
            int y = 11 + (7 - Math.abs(u)) / 2;
            for (int v = 3; v <= 12; v++) {
                if (Math.abs(u) % 2 == 1) {
                    b.directional(u, y, v, Material.WAXED_OXIDIZED_CUT_COPPER_STAIRS,
                            -Integer.signum(u), 0);
                } else {
                    b.put(u, y, v, Material.WAXED_OXIDIZED_CUT_COPPER);
                }
            }
        }
        b.put(0, 7, 5, Material.CARTOGRAPHY_TABLE);
        b.put(-1, 7, 5, Material.BOOKSHELF);
        b.put(1, 7, 5, Material.BOOKSHELF);
        b.lantern(1, 8, 5, false);
        for (int u : new int[] {-3, 3}) {
            b.put(u, 7, 10, Material.BARREL);
        }
    }

    private static void beacon(PlanBuilder b) {
        // A five-block cruciform lantern on the port quarter is visible through every lens.
        for (int du = -1; du <= 1; du++) {
            for (int dv = -1; dv <= 1; dv++) {
                int u = -7 + du;
                int v = 15 + dv;
                boolean corner = du != 0 && dv != 0;
                b.put(u, 7, v, Material.DARK_PRISMARINE);
                if (!corner) {
                    b.put(u, 8, v, Material.CALCITE);
                    b.put(u, 9, v, Material.WAXED_CUT_COPPER);
                    b.put(u, 10, v, Material.CALCITE);
                    for (int y = 11; y <= 12; y++) {
                        b.put(u, y, v, du == 0 && dv == 0 ? Material.SEA_LANTERN : Material.GLASS);
                    }
                }
                b.put(u, 13, v, Material.WAXED_OXIDIZED_CUT_COPPER_SLAB);
            }
        }
        b.put(-7, 13, 15, Material.WAXED_OXIDIZED_CUT_COPPER);
        b.put(-7, 14, 15, Material.SEA_LANTERN);
    }
}
