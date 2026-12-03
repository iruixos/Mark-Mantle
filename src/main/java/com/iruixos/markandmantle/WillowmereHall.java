package com.iruixos.markandmantle;

import org.bukkit.Material;

import static org.bukkit.Material.*;

/** A mangrove survey station built around an open wet garden. */
final class WillowmereHall {
    private WillowmereHall() {}

    static boolean foundation(int u, int v) {
        return (Math.abs(u) <= 6 && v >= 1 && v <= 4)
                || (Math.abs(u) <= 10 && v >= 5 && v <= 23);
    }

    static void build(HallBuilder.PlanBuilder b) {
        for (int v = 1; v <= 23; v++) {
            int width = v < 5 ? 6 : 10;
            for (int u = -width; u <= width; u++) {
                boolean sill = Math.abs(u) == width || v == 23;
                Material floor = sill ? MUD_BRICKS : MANGROVE_PLANKS;
                if (!sill && Math.abs(u) <= 1 && v <= 15) {
                    floor = BAMBOO_MOSAIC;
                }
                b.put(u, 0, v, floor);
            }
        }
        porch(b);
        garden(b);
        rearHouse(b);
        galleryStairs(b);
    }

    private static void porch(HallBuilder.PlanBuilder b) {
        for (int u = -2; u <= 2; u++) {
            b.directional(u, 0, 0, MUD_BRICK_STAIRS, 0, 1);
        }
        // Open timber gateway leaves the registrar visible from the landing.
        for (int v = 0; v <= 5; v++) {
            for (int u = -7; u <= 7; u++) {
                int roof = 5 + (7 - Math.abs(u)) / 3;
                b.put(u, roof, v, WAXED_WEATHERED_CUT_COPPER);
                if (v == 1 || v == 4) {
                    for (int y = 5; y < roof; y++) {
                        b.put(u, y, v, MANGROVE_PLANKS);
                    }
                }
            }
        }
        for (int v : new int[] {1, 4}) {
            for (int u : new int[] {-6, 6}) {
                post(b, u, v, 1, 4);
            }
            for (int u = -6; u <= 6; u++) {
                b.put(u, 5, v, MANGROVE_PLANKS);
            }
        }
        for (int u = -6; u <= 6; u++) {
            b.put(u, 4, 1, STRIPPED_MANGROVE_WOOD);
        }
        b.directional(0, 4, 0, MANGROVE_WALL_SIGN, 0, -1);
        b.lantern(-5, 3, 1, true);
        b.lantern(5, 3, 1, true);
        for (int u = -5; u <= -2; u++) {
            b.put(u, 1, 3, u == -5 ? CARTOGRAPHY_TABLE : STRIPPED_MANGROVE_WOOD);
        }
        b.put(-5, 2, 3, POTTED_FERN);
        post(b, -3, 5, 1, 4);
        b.directional(-3, 3, 4, MANGROVE_WALL_SIGN, 0, -1);
        b.put(4, 1, 3, BARREL);
        b.lantern(4, 2, 3, false);
    }

    private static void garden(HallBuilder.PlanBuilder b) {
        for (int side : new int[] {-1, 1}) {
            // Mud-lined tanks hold shallow still water above a continuous planted floor.
            for (int v = 8; v <= 13; v++) {
                for (int distance = 2; distance <= 5; distance++) {
                    int u = side * distance;
                    boolean bank = distance == 2 || distance == 5 || v == 8 || v == 13;
                    b.put(u, 0, v, PACKED_MUD);
                    b.put(u, 1, v, bank ? MUD_BRICKS : WATER);
                }
            }
            b.put(side * 3, 2, 9, LILY_PAD);
            b.put(side * 4, 2, 12, LILY_PAD);
            for (int v : new int[] {8, 13}) {
                int u = side * 5;
                b.put(u, 1, v, MOSS_BLOCK);
                b.put(u, 2, v, FERN);
            }
            // Covered side walks have mud-brick sills, glass specimen windows and timber piers.
            for (int v = 5; v <= 15; v++) {
                boolean pier = v == 5 || v == 8 || v == 11 || v == 15;
                for (int y = 1; y <= 4; y++) {
                    Material wall = pier ? STRIPPED_MANGROVE_LOG : y == 1 ? MUD_BRICKS : LIGHT_GRAY_STAINED_GLASS;
                    b.put(side * 10, y, v, wall);
                }
                for (int d = 6; d <= 11; d++) {
                    b.put(side * d, 5, v, d == 6 || d == 11 ? MANGROVE_SLAB : WAXED_WEATHERED_CUT_COPPER);
                }
                if (v == 5 || v == 10 || v == 15) {
                    post(b, side * 6, v, 1, 4);
                    for (int d = 6; d <= 10; d++) {
                        b.put(side * d, 4, v, MANGROVE_PLANKS);
                    }
                    b.lantern(side * 8, 3, v, true);
                }
            }
        }
    }

    private static void rearHouse(HallBuilder.PlanBuilder b) {
        for (int v = 16; v <= 23; v++) {
            for (int u = -10; u <= 10; u++) {
                b.put(u, 5, v, MANGROVE_PLANKS);
                if (Math.abs(u) == 10 || v == 23) {
                    boolean pier = Math.abs(u) == 10 && (v % 2 == 1 || v == 16)
                            || v == 23 && u % 4 == 0;
                    for (int y = 1; y <= 10; y++) {
                        if (y == 5) continue;
                        boolean window = y == 2 || y == 3 || y == 7 || y == 8;
                        Material wall = pier ? STRIPPED_MANGROVE_LOG : window ? GREEN_STAINED_GLASS : MUD_BRICKS;
                        b.put(u, y, v, wall);
                    }
                }
                if (v == 16) {
                    if (Math.abs(u) < 5 || Math.abs(u) > 7) {
                        for (int y = 1; y <= 4; y++) {
                            b.put(u, y, v, y == 3 && Math.abs(u) == 3 ? OCHRE_FROGLIGHT : MUD_BRICKS);
                        }
                    } else {
                        b.put(u, 4, v, STRIPPED_MANGROVE_WOOD);
                    }
                    if (Math.abs(u) >= 2) {
                        b.put(u, 6, v, STRIPPED_MANGROVE_WOOD);
                    }
                }
                if (u == 0 && v >= 17) {
                    for (int y = 1; y <= 4; y++) {
                        b.put(u, y, v, y == 3 && v == 19 ? OCHRE_FROGLIGHT : MUD_BRICKS);
                    }
                }
            }
        }
        // A gabled copper roof spans the rear house. Fill the gable ends up to each slope.
        for (int v = 15; v <= 24; v++) {
            int rise = Math.min(v - 15, 24 - v);
            for (int u = -11; u <= 11; u++) {
                if (v == 19 || v == 20) {
                    b.put(u, 10 + rise, v, WAXED_WEATHERED_CUT_COPPER);
                } else {
                    b.directional(u, 10 + rise, v, WAXED_WEATHERED_CUT_COPPER_STAIRS, 0, v < 19 ? 1 : -1);
                }
                if (Math.abs(u) == 10 && v >= 16 && v <= 23) {
                    for (int y = 10; y < 10 + rise; y++) {
                        b.put(u, y, v, y == 12 && (v == 19 || v == 20) ? OCHRE_FROGLIGHT : MANGROVE_PLANKS);
                    }
                }
            }
        }
        for (int u : new int[] {-10, -5, 5, 10}) {
            post(b, u, 16, 6, 10);
        }
        for (int u = -10; u <= 10; u++) {
            b.put(u, 10, 16, STRIPPED_MANGROVE_WOOD);
        }
        b.lantern(-3, 9, 16, true);
        b.lantern(3, 9, 16, true);

        // The west field laboratory has a sample bench; the east watch has two made-up bunks.
        b.put(-8, 1, 21, CAULDRON);
        b.put(-8, 1, 22, BARREL);
        b.put(-7, 1, 22, STRIPPED_MANGROVE_WOOD);
        b.put(-7, 2, 22, POTTED_RED_MUSHROOM);
        b.put(-6, 1, 22, BOOKSHELF);
        b.lantern(-6, 2, 22, false);
        b.put(-2, 1, 20, CRAFTING_TABLE);
        b.bed(4, 1, 21, GREEN_BED);
        b.bed(8, 1, 21, GREEN_BED);
        b.put(6, 1, 22, BARREL);
        b.lantern(6, 2, 22, false);
        // Chart cabinet below the gallery's rear windows.
        b.put(-1, 6, 22, BOOKSHELF);
        b.put(0, 6, 22, CARTOGRAPHY_TABLE);
        b.put(1, 6, 22, BOOKSHELF);
        b.lantern(1, 7, 22, false);
        b.put(-1, 7, 22, POTTED_MANGROVE_PROPAGULE);
    }

    private static void galleryStairs(HallBuilder.PlanBuilder b) {
        for (int step = 1; step <= 5; step++) {
            int v = 10 + step;
            for (int u = -1; u <= 1; u++) {
                for (int y = 1; y < step; y++) {
                    b.put(u, y, v, MUD_BRICKS);
                }
                b.directional(u, step, v, MANGROVE_STAIRS, 0, 1);
            }
            if (step >= 4) {
                for (int u : new int[] {-2, 2}) {
                    for (int y = 1; y <= step; y++) {
                        b.put(u, y, v, MUD_BRICKS);
                    }
                    b.put(u, step + 1, v, MANGROVE_SLAB);
                }
            }
        }
    }

    private static void post(HallBuilder.PlanBuilder b, int u, int v, int bottom, int top) {
        for (int y = bottom; y <= top; y++) {
            b.put(u, y, v, STRIPPED_MANGROVE_LOG);
        }
    }
}
