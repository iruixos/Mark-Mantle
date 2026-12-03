package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallBuilder.Facing;
import com.iruixos.markandmantle.HallBuilder.PlanBuilder;
import org.bukkit.Material;
import java.util.Map;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Door;

import java.util.ArrayList;
import java.util.List;

final class RedMesaLodge {
    static final Point FORMER_RECEPTIONIST = new Point(0, 1, 11);
    static final Point MEETING_DOOR = new Point(-2, 1, 16);
    private static final Point MEETING_SIGN = new Point(-1, 3, MEETING_DOOR.z());
    private static final Point KITCHEN_SIGN = new Point(1, 3, 16);
    private static final Point WEST_BUNKS_SIGN = new Point(-1, 3, 21);
    private static final Point EAST_BUNKS_SIGN = new Point(1, 3, 21);
    private static final List<Point> ROOF_LANTERNS = roofLanterns();
    static final List<HallFixture> LOBBY_FIXTURES = lobbyFixtures();
    static final List<HallFixture> KITCHEN_FIXTURES = kitchenFixtures();
    static final List<HallFixture> MEETING_FIXTURES = meetingFixtures();
    static final List<HallFixture> BUNK_FIXTURES = bunkFixtures();

    private RedMesaLodge() {}

    private static List<Point> roofLanterns() {
        List<Point> positions = new ArrayList<>();
        for (int u : new int[]{-9, -4, 4, 9}) {
            for (int v : new int[]{6, 13, 20}) {
                positions.add(new Point(u, 6, v));
            }
        }
        return List.copyOf(positions);
    }

    private static List<HallFixture> lobbyFixtures() {
        List<HallFixture> fixtures = new ArrayList<>();
        for (Rank rank : Rank.values()) {
            Point lectern = HallLayout.RED_MESA.lectern(rank);
            fixtures.add(new HallFixture(new Point(lectern.x() - Integer.signum(lectern.x()), 4, lectern.z()),
                    Material.LANTERN, BlockFace.UP, Material.ACACIA_PLANKS));
        }
        for (int side : new int[]{-1, 1}) {
            for (int u = 6; u <= 8; u++) {
                fixtures.add(onFloor(side * u, 4, Material.ACACIA_STAIRS));
            }
            fixtures.add(onFloor(side * 7, 13, side < 0 ? Material.BOOKSHELF : Material.BARREL));
            addPlanter(fixtures, side * 10, 4, side < 0 ? Material.POTTED_CACTUS : Material.POTTED_DEAD_BUSH);
            addPlanter(fixtures, side * 7, 12, side < 0 ? Material.POTTED_ACACIA_SAPLING : Material.POTTED_FERN);
            for (int v = 5; v <= 7; v++) {
                Material border = v == 6 ? Material.YELLOW_CARPET : Material.BROWN_CARPET;
                fixtures.add(new HallFixture(new Point(side, 1, v), border, BlockFace.DOWN, Material.CUT_RED_SANDSTONE));
            }
        }
        return List.copyOf(fixtures);
    }

    private static List<HallFixture> kitchenFixtures() {
        List<HallFixture> fixtures = new ArrayList<>();

        // The north worktop has a raised display shelf between two pantry cupboards.
        for (int u = 4; u <= 8; u++) {
            Material base = u % 2 == 0 ? Material.BARREL : Material.SMOOTH_RED_SANDSTONE;
            Material upper = u == 4 || u == 8 ? Material.BARREL : Material.ACACIA_SLAB;
            fixtures.add(onFloor(u, 15, base));
            fixtures.add(onTop(u, 2, 15, upper, base));
        }
        fixtures.add(onTop(5, 3, 15, Material.FLOWER_POT, Material.ACACIA_SLAB));
        fixtures.add(onTop(6, 3, 15, Material.POTTED_FERN, Material.ACACIA_SLAB));
        fixtures.add(onTop(7, 3, 15, Material.LANTERN, Material.ACACIA_SLAB));

        // Extend the prep worktop on both sides of the existing cauldron and storage.
        for (int u : new int[]{3, 4, 5, 9, 10, 11}) {
            Material material = u == 3 || u == 10 ? Material.BARREL : Material.SMOOTH_RED_SANDSTONE;
            fixtures.add(onFloor(u, 18, material));
        }
        fixtures.add(onTop(4, 2, 18, Material.POTTED_BROWN_MUSHROOM, Material.SMOOTH_RED_SANDSTONE));
        fixtures.add(onTop(9, 2, 18, Material.CAKE, Material.SMOOTH_RED_SANDSTONE));
        fixtures.add(onTop(11, 2, 18, Material.LANTERN, Material.SMOOTH_RED_SANDSTONE));
        return List.copyOf(fixtures);
    }

    private static List<HallFixture> meetingFixtures() {
        List<HallFixture> fixtures = new ArrayList<>();

        // Keep the route from the door to the cartography table open.
        for (int u = -11; u <= -3; u++) {
            Material colour = u == -11 || u == -3 ? Material.BROWN_CARPET
                    : (u & 1) == 0 ? Material.YELLOW_CARPET : Material.ORANGE_CARPET;
            fixtures.add(onFloor(u, 16, colour));
        }

        for (int u = -9; u <= -6; u++) {
            Material base = (u & 1) == 0 ? Material.BARREL : Material.BOOKSHELF;
            fixtures.add(onFloor(u, 15, base));
        }
        fixtures.add(onTop(-9, 2, 15, Material.POTTED_DEAD_BUSH, Material.BOOKSHELF));
        fixtures.add(new HallFixture(new Point(-8, 2, 15), Material.ACACIA_SIGN, BlockFace.DOWN, Material.BARREL,
                List.of("", "Expedition", "Briefings")));
        fixtures.add(new HallFixture(new Point(-7, 2, 15), Material.ACACIA_SIGN, BlockFace.DOWN, Material.BOOKSHELF,
                List.of("", "Route Maps", "Field Notes")));
        fixtures.add(onTop(-6, 2, 15, Material.LANTERN, Material.BARREL));

        fixtures.add(onFloor(-10, 15, Material.CHISELED_RED_SANDSTONE));
        fixtures.add(onTop(-10, 2, 15, Material.RED_BANNER, Material.CHISELED_RED_SANDSTONE));
        fixtures.add(onFloor(-4, 15, Material.CHISELED_RED_SANDSTONE));
        fixtures.add(onTop(-4, 2, 15, Material.YELLOW_BANNER, Material.CHISELED_RED_SANDSTONE));

        fixtures.add(onFloor(-11, 17, Material.STRIPPED_ACACIA_WOOD));
        fixtures.add(onTop(-11, 2, 17, Material.FLOWER_POT, Material.STRIPPED_ACACIA_WOOD));
        fixtures.add(onFloor(-5, 17, Material.STRIPPED_ACACIA_WOOD));
        fixtures.add(onTop(-5, 2, 17, Material.POTTED_CACTUS, Material.STRIPPED_ACACIA_WOOD));
        fixtures.add(onFloor(-4, 18, Material.CUT_RED_SANDSTONE));
        fixtures.add(onTop(-4, 2, 18, Material.LANTERN, Material.CUT_RED_SANDSTONE));
        return List.copyOf(fixtures);
    }

    private static List<HallFixture> bunkFixtures() {
        List<HallFixture> fixtures = new ArrayList<>();
        for (int side : new int[]{-1, 1}) {
            boolean west = side < 0;
            Material carpet = west ? Material.RED_CARPET : Material.ORANGE_CARPET;
            Material banner = west ? Material.RED_BANNER : Material.ORANGE_BANNER;

            // The original brown bed mats form part of the runner.
            for (int u : new int[]{3, 4, 6, 7, 8, 10, 11, 12}) {
                Material colour = switch (u) {
                    case 3, 12 -> Material.BROWN_CARPET;
                    case 6, 10 -> Material.YELLOW_CARPET;
                    default -> carpet;
                };
                fixtures.add(onFloor(side * u, 20, colour));
            }

            fixtures.add(onTop(side * 6, 2, 22, Material.LANTERN, Material.BARREL));
            fixtures.add(onTop(side * 10, 2, 22, Material.LANTERN, Material.BARREL));
            fixtures.add(onFloor(side * 7, 22, Material.BOOKSHELF));
            fixtures.add(onTop(side * 7, 2, 22, Material.FLOWER_POT, Material.BOOKSHELF));
            fixtures.add(onFloor(side * 8, 22, Material.CHISELED_RED_SANDSTONE));
            fixtures.add(new HallFixture(new Point(side * 8, 2, 22), banner, BlockFace.DOWN,
                    Material.CHISELED_RED_SANDSTONE, List.of(), true));

            fixtures.add(onFloor(side * 11, 21, Material.ACACIA_STAIRS));
            fixtures.add(onFloor(side * 12, 21, Material.ACACIA_STAIRS));
            addPlanter(fixtures, side * 3, 22, west ? Material.POTTED_CACTUS : Material.POTTED_DEAD_BUSH);
            addPlanter(fixtures, side * 12, 22, west ? Material.POTTED_FERN : Material.POTTED_ACACIA_SAPLING);
        }
        return List.copyOf(fixtures);
    }

    private static HallFixture onFloor(int u, int v, Material material) {
        return new HallFixture(new Point(u, 1, v), material, BlockFace.DOWN, Material.ACACIA_PLANKS);
    }

    private static HallFixture onTop(int u, int y, int v, Material material, Material support) {
        return new HallFixture(new Point(u, y, v), material, BlockFace.DOWN, support);
    }

    private static void addPlanter(List<HallFixture> fixtures, int u, int v, Material plant) {
        fixtures.add(onFloor(u, v, Material.CUT_RED_SANDSTONE));
        fixtures.add(onTop(u, 2, v, plant, Material.CUT_RED_SANDSTONE));
    }

    static void build(PlanBuilder builder, Facing facing) {
        buildShell(builder);
        buildPortico(builder);
        buildRoof(builder);
        for (Point position : ROOF_LANTERNS) {
            builder.lantern(position.x(), position.y(), position.z(), false);
        }
        buildReception(builder);
        placeFixtures(builder, facing, LOBBY_FIXTURES);
        buildRooms(builder);
        furnishRooms(builder);
        placeFixtures(builder, facing, KITCHEN_FIXTURES);
        placeFixtures(builder, facing, MEETING_FIXTURES);
        placeFixtures(builder, facing, BUNK_FIXTURES);
    }

    private static void placeFixtures(PlanBuilder builder, Facing facing, List<HallFixture> fixtures) {
        for (HallFixture fixture : fixtures) {
            Point point = fixture.position();
            builder.put(point.x(), point.y(), point.z(), fixture.blockData(facing));
        }
    }

    static void labelRooms(Map<Point, List<String>> labels, Hall hall) {
        labels.put(hall.at(MEETING_SIGN), List.of("", "Meeting Room"));
        labels.put(hall.at(KITCHEN_SIGN), List.of("", "Kitchen"));
        labels.put(hall.at(WEST_BUNKS_SIGN), List.of("", "West Bunks"));
        labels.put(hall.at(EAST_BUNKS_SIGN), List.of("", "East Bunks"));
        for (HallFixture fixture : MEETING_FIXTURES) {
            if (!fixture.signLines().isEmpty()) {
                labels.put(hall.at(fixture.position()), fixture.signLines());
            }
        }
    }

    private static void buildShell(PlanBuilder builder) {
        for (int u = -13; u <= 13; u++) {
            for (int v = 3; v <= 23; v++) {
                boolean exterior = Math.abs(u) == 13 || v == 3 || v == 23;
                boolean runner = Math.abs(u) <= 1 && v <= 14;
                Material floor = exterior || runner
                        ? Material.CUT_RED_SANDSTONE : Material.ACACIA_PLANKS;
                if (runner && (v - 4) % 4 == 0) {
                    floor = Material.YELLOW_TERRACOTTA;
                }
                builder.put(u, 0, v, floor);
                if (!exterior) {
                    continue;
                }
                boolean endWall = v == 3 || v == 23;
                boolean post = endWall ? Math.abs(u) == 13 || Math.abs(u) == 6 || u == 0
                        : (v - 3) % 4 == 0;
                boolean window = endWall ? Math.abs(u) == 3 || Math.abs(u) == 9 || Math.abs(u) == 10
                        : v == 7 || v == 9 || v == 13 || v == 16 || v == 20 || v == 22;
                for (int y = 1; y <= 4; y++) {
                    Material material = switch (y) {
                        case 1 -> Material.RED_SANDSTONE;
                        case 2 -> Material.ORANGE_TERRACOTTA;
                        case 3 -> Material.TERRACOTTA;
                        default -> Material.RED_TERRACOTTA;
                    };
                    if (post) {
                        material = Material.STRIPPED_ACACIA_LOG;
                    } else if (window && (y == 2 || y == 3)) {
                        material = Material.YELLOW_STAINED_GLASS;
                    }
                    builder.put(u, y, v, material);
                }
            }
        }
    }

    private static void buildPortico(PlanBuilder builder) {
        for (int u = -6; u <= 6; u++) {
            for (int v = 1; v <= 2; v++) {
                builder.put(u, 0, v, Material.SMOOTH_RED_SANDSTONE);
            }
            for (int v = 0; v <= 3; v++) {
                builder.put(u, 5, v, v == 0 ? Material.CUT_RED_SANDSTONE : Material.ACACIA_PLANKS);
            }
            builder.put(u, 4, 0, Material.ACACIA_SLAB);
        }
        for (int u = -3; u <= 3; u++) {
            builder.directional(u, 0, 0, Material.RED_SANDSTONE_STAIRS, 0, 1);
        }
        for (int u : new int[]{-6, 6}) {
            builder.put(u, 1, 1, Material.CHISELED_RED_SANDSTONE);
            for (int y = 2; y <= 4; y++) {
                builder.put(u, y, 1, Material.STRIPPED_ACACIA_LOG);
            }
        }
        for (int u : new int[]{-1, 0}) {
            builder.door(u, 1, 3, Material.ACACIA_DOOR, 0, -1, u == -1 ? Door.Hinge.LEFT : Door.Hinge.RIGHT);
        }
        builder.put(0, 4, 3, Material.CHISELED_RED_SANDSTONE);
        builder.directional(0, 4, 2, Material.ACACIA_WALL_SIGN, 0, -1);
        builder.lantern(-3, 4, 1, true);
        builder.lantern(3, 4, 1, true);
    }

    private static void buildRoof(PlanBuilder builder) {
        for (int u = -14; u <= 14; u++) {
            for (int v = 2; v <= 24; v++) {
                boolean eave = Math.abs(u) == 14 || v == 2 || v == 24;
                boolean monitorOpening = Math.abs(u) < 3 && v > 7 && v < 13;
                if (eave) {
                    if (v != 2 || Math.abs(u) > 6) {
                        builder.put(u, 5, v, Material.SMOOTH_RED_SANDSTONE_SLAB);
                    }
                } else if (!monitorOpening) {
                    builder.put(u, 5, v, Material.ACACIA_PLANKS);
                }
                boolean parapet = Math.abs(u) == 13 && v >= 3 && v <= 23
                        || (v == 3 || v == 23) && Math.abs(u) <= 13;
                if (parapet) {
                    boolean cap = (v == 3 || v == 23) ? u % 4 == 0 : (v - 3) % 4 == 0;
                    builder.put(u, 6, v, cap ? Material.CHISELED_RED_SANDSTONE : Material.RED_TERRACOTTA);
                    builder.put(u, 7, v, cap ? Material.SMOOTH_RED_SANDSTONE_SLAB : Material.ACACIA_SLAB);
                }
            }
        }
        // A glazed, raised roof section brings daylight into the bounty lobby.
        for (int u = -3; u <= 3; u++) {
            for (int v = 7; v <= 13; v++) {
                if (Math.abs(u) == 3 || v == 7 || v == 13) {
                    boolean corner = Math.abs(u) == 3 && (v == 7 || v == 13);
                    builder.put(u, 6, v, corner ? Material.STRIPPED_ACACIA_LOG : Material.ORANGE_STAINED_GLASS);
                    builder.put(u, 7, v, Material.CUT_RED_SANDSTONE);
                }
                builder.put(u, 8, v, Material.SMOOTH_RED_SANDSTONE_SLAB);
            }
        }
    }

    private static void buildReception(PlanBuilder builder) {
        for (int u = -2; u <= 2; u++) {
            builder.put(u, 1, 9, u == 0 ? Material.BARREL : Material.STRIPPED_ACACIA_WOOD);
        }
        builder.put(-2, 2, 9, Material.BELL);
        builder.lantern(2, 2, 9, false);
        builder.directional(0, 3, 13, Material.ACACIA_WALL_SIGN, 0, -1);
        builder.put(-4, 1, 13, Material.BOOKSHELF);
        builder.directional(4, 1, 13, Material.CHISELED_BOOKSHELF, 0, -1);
        for (int u : new int[]{-6, 6}) {
            for (int v : new int[]{5, 11}) {
                builder.lantern(u, 4, v, true);
            }
            builder.directional(u, 1, 5, Material.ACACIA_STAIRS, -Integer.signum(u), 0);
        }
        for (int v = 5; v <= 7; v++) {
            builder.put(0, 1, v, Material.ORANGE_CARPET);
        }
    }

    private static void buildRooms(PlanBuilder builder) {
        for (int u = -12; u <= 12; u++) {
            for (int y = 1; y <= 4; y++) {
                if (Math.abs(u) > 1 || y >= 3) {
                    builder.put(u, y, 14, y == 3 && Math.abs(u) <= 1 ? Material.CUT_RED_SANDSTONE : Material.TERRACOTTA);
                }
                if (Math.abs(u) >= 3) {
                    builder.put(u, y, 19, y == 4 ? Material.STRIPPED_ACACIA_LOG : Material.TERRACOTTA);
                }
            }
        }
        for (int side : new int[]{-1, 1}) {
            int wall = side * 2;
            for (int v = 15; v <= 22; v++) {
                for (int y = 1; y <= 4; y++) {
                    builder.put(wall, y, v, y == 4 ? Material.STRIPPED_ACACIA_LOG : Material.ORANGE_TERRACOTTA);
                }
            }
            for (int v : new int[]{MEETING_DOOR.z(), 21}) {
                builder.door(wall, 1, v, Material.ACACIA_DOOR, -side, 0,
                        side < 0 ? Door.Hinge.LEFT : Door.Hinge.RIGHT);
                builder.directional(side, 3, v, Material.ACACIA_WALL_SIGN, -side, 0);
            }
            for (int u : new int[]{side * 5, side * 10}) {
                builder.lantern(u, 4, 17, true);
                builder.lantern(u, 4, 21, true);
            }
        }
        builder.lantern(0, 4, 16, true);
        builder.lantern(0, 4, 21, true);
    }

    private static void furnishRooms(PlanBuilder builder) {
        for (int u = -10; u <= -6; u++) {
            builder.put(u, 1, 17, Material.STRIPPED_ACACIA_WOOD);
            builder.put(u, 2, 17, Material.ACACIA_PRESSURE_PLATE);
            builder.directional(u, 1, 18, Material.ACACIA_STAIRS, 0, 1);
        }
        builder.put(-12, 1, 15, Material.CARTOGRAPHY_TABLE);
        builder.put(-11, 1, 15, Material.BOOKSHELF);

        builder.put(12, 1, 15, Material.BARREL);
        builder.directional(12, 1, 16, Material.SMOKER, -1, 0);
        builder.directional(12, 1, 17, Material.FURNACE, -1, 0);
        builder.put(12, 1, 18, Material.CRAFTING_TABLE);
        builder.put(8, 1, 18, Material.CAULDRON);
        builder.put(7, 1, 18, Material.SMOOTH_RED_SANDSTONE);
        builder.put(6, 1, 18, Material.BARREL);
        builder.put(10, 1, 15, Material.ACACIA_SLAB);

        for (int side : new int[]{-1, 1}) {
            Material bed = side < 0 ? Material.RED_BED : Material.ORANGE_BED;
            for (int u : new int[]{side * 5, side * 9}) {
                builder.bed(u, 21, bed);
                builder.put(u + side, 1, 22, Material.BARREL);
                builder.put(u, 1, 20, Material.BROWN_CARPET);
            }
        }
    }
}
