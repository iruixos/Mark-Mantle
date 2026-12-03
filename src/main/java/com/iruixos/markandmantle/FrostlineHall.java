package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallBuilder.Facing;
import com.iruixos.markandmantle.HallBuilder.PlanBuilder;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.block.sign.Side;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

final class FrostlineHall {
    private static final int STAIR_ROW = 12;
    private static final int SERVICE_Y = -5;
    private static final int QUARTERS_Y = -11;
    private static final List<Point> PASSAGE = List.of(
            new Point(3, SERVICE_Y, 11), new Point(2, SERVICE_Y, 10));
    private static final List<Point> PASSAGE_WALLS = List.of(
            new Point(4, SERVICE_Y, 10), new Point(3, SERVICE_Y, 9));

    static final List<HallFixture> DECORATIONS = decorations();
    static final List<HallFixture> SERVICE_DECORATIONS = serviceDecorations();
    private static final List<FurnishingEdit> KITCHEN_COUNTER = List.of(
            kitchenEdit(4, 1, 7, Material.FLOWER_POT, Material.AIR),
            kitchenEdit(4, 0, 7, Material.POLISHED_ANDESITE, Material.AIR),
            kitchenEdit(4, 0, 8, Material.CAULDRON, Material.AIR),
            kitchenEdit(5, 0, 8, Material.POLISHED_ANDESITE, Material.AIR),
            kitchenEdit(5, 0, 10, Material.POLISHED_ANDESITE, Material.AIR),
            kitchenEdit(6, 0, 4, Material.AIR, Material.POLISHED_ANDESITE),
            kitchenEdit(6, 0, 7, Material.AIR, Material.CAULDRON),
            kitchenEdit(6, 1, 4, Material.AIR, Material.POTTED_FERN),
            kitchenEdit(6, 2, 8, Material.AIR, Material.SPRUCE_PLANKS),
            kitchenEdit(6, 2, 9, Material.AIR, Material.SPRUCE_PLANKS),
            kitchenEdit(6, 2, 10, Material.AIR, Material.SPRUCE_PLANKS));

    static final List<HallFixture> ROOM_DECORATIONS = roomDecorations();
    private static final List<FurnishingEdit> REAR_ROOM_SHELF = List.of(
            new FurnishingEdit(new Point(4, QUARTERS_Y + 1, 7), Material.POTTED_FERN, Material.AIR),
            new FurnishingEdit(new Point(4, QUARTERS_Y, 7), Material.BOOKSHELF, Material.AIR),
            new FurnishingEdit(new Point(6, QUARTERS_Y, 9), Material.AIR, Material.BOOKSHELF),
            new FurnishingEdit(new Point(6, QUARTERS_Y + 1, 9), Material.AIR, Material.POTTED_FERN));
    private static final List<FormerDormitory> FORMER_DORMITORIES = List.of(
            new FormerDormitory(4, "Dormitory I", "Private Room III"),
            new FormerDormitory(7, "Dormitory II", "Private Room IV"));

    private record FurnishingEdit(Point position, Material original, Material replacement) {}

    private record FormerDormitory(int in, String oldName, String newName) {
        Point foot() {
            return new Point(-5, QUARTERS_Y, in);
        }

        Point head() {
            return new Point(-5, QUARTERS_Y, in + 1);
        }

        Point retainedFoot() { return new Point(-6, QUARTERS_Y, in); }
        Point retainedHead() { return new Point(-6, QUARTERS_Y, in + 1); }

        Point sign() {
            return new Point(-1, QUARTERS_Y + 2, in);
        }
    }

    private FrostlineHall() {}

    static boolean inside(int u, int v) {
        if (v < 2 || v > 15) {
            return false;
        }
        int width = switch (v) {
            case 2, 15 -> 4;
            case 3, 14 -> 6;
            default -> 7;
        };
        return Math.abs(u) <= width;
    }

    private static boolean edge(int u, int v) {
        return !inside(u - 1, v) || !inside(u + 1, v) || !inside(u, v - 1) || !inside(u, v + 1);
    }

    static Point legacyLectern(Rank rank) {
        return switch (rank) {
            case D -> new Point(-5, 1, 6);
            case C -> new Point(-5, 7, 6);
            case B -> new Point(5, 7, 8);
            case A -> new Point(-5, 13, 6);
            case S -> new Point(5, 13, 8);
        };
    }

    static void build(PlanBuilder builder, Facing facing, boolean legacyBoards) {
        buildTower(builder);
        buildEntrance(builder);
        buildStairs(builder, facing);
        furnishReception(builder);
        furnishUpperFloors(builder, legacyBoards);
        for (HallFixture fixture : DECORATIONS) {
            Point p = fixture.position();
            builder.put(p.x(), p.y(), p.z(), fixture.blockData(facing));
        }
        buildServiceLevel(builder, facing);
        buildQuarters(builder, facing);
        buildCrown(builder);
    }

    private static void buildTower(PlanBuilder builder) {
        for (int u = -7; u <= 7; u++) {
            for (int v = 2; v <= 15; v++) {
                if (!inside(u, v)) {
                    continue;
                }
                boolean wall = edge(u, v);
                for (int y = -12; y <= 18; y++) {
                    int course = Math.floorMod(y, 6);
                    if (course == 0) {
                        builder.put(u, y, v, wall ? Material.POLISHED_ANDESITE : floor(u, v, y));
                    } else if (wall) {
                        builder.put(u, y, v, wallBlock(u, y, v, course));
                    } else if (y < 0) {
                        builder.put(u, y, v, Material.AIR);
                    }
                }
            }
        }
        for (int side : new int[]{-1, 1}) {
            for (int v : new int[]{5, 12}) {
                builder.put(side * 8, 0, v, Material.POLISHED_DEEPSLATE);
                for (int y = 1; y <= 3; y++) {
                    builder.put(side * 8, y, v, y == 2 ? Material.CRACKED_STONE_BRICKS : Material.STONE_BRICKS);
                }
                builder.directional(side * 8, 4, v, Material.STONE_BRICK_STAIRS, -side, 0);
            }
        }
    }

    private static Material floor(int u, int v, int y) {
        if (Math.abs(u) <= 1 && v < 10) {
            return Math.floorMod(u + v, 3) == 0 ? Material.CYAN_TERRACOTTA : Material.POLISHED_ANDESITE;
        }
        return switch (y) {
            case -12, 0 -> Material.SPRUCE_PLANKS;
            case -6 -> Material.STONE_BRICKS;
            default -> Material.POLISHED_ANDESITE;
        };
    }

    private static Material wallBlock(int u, int y, int v, int course) {
        if (y >= 0) {
            boolean window = Math.abs(u) == 7 && (v == 5 || v == 10 || v == 12)
                    || (v == 2 || v == 15) && Math.abs(u) == 3;
            if (window && (course == 2 || course == 3)) {
                return course == 2 ? Material.PACKED_ICE : Material.LIGHT_BLUE_STAINED_GLASS;
            }
            if ((Math.abs(u) == 7 && (v == 4 || v == 13) || Math.abs(u) == 4 && (v == 2 || v == 15))
                    && course == 4) {
                return Material.BLUE_ICE;
            }
        }
        return switch (Math.floorMod(u * 7 + y * 3 + v, 11)) {
            case 0, 1 -> Material.CRACKED_STONE_BRICKS;
            case 2, 3 -> Material.MOSSY_STONE_BRICKS;
            default -> Material.STONE_BRICKS;
        };
    }

    private static void buildEntrance(PlanBuilder builder) {
        for (int u = -2; u <= 2; u++) {
            builder.directional(u, 0, 0, Material.STONE_BRICK_STAIRS, 0, 1);
            builder.put(u, 0, 1, Material.POLISHED_ANDESITE);
        }
        for (int u : new int[]{-1, 0}) {
            builder.door(u, 1, 2, Material.SPRUCE_DOOR, 0, -1, u == -1 ? Door.Hinge.LEFT : Door.Hinge.RIGHT);
        }
        for (int u : new int[]{-2, 2}) {
            builder.put(u, 1, 2, Material.POLISHED_ANDESITE);
            builder.put(u, 2, 2, Material.POLISHED_ANDESITE);
            builder.put(u, 3, 2, Material.CHISELED_STONE_BRICKS);
            builder.put(u, 0, 1, Material.CHISELED_STONE_BRICKS);
            builder.lantern(u, 1, 1, false);
        }
        builder.put(0, 3, 2, Material.CHISELED_STONE_BRICKS);
        builder.directional(0, 3, 1, Material.SPRUCE_WALL_SIGN, 0, -1);
    }

    private static void buildStairs(PlanBuilder builder, Facing facing) {
        for (int base = -12; base <= 6; base += 6) {
            int upperFloor = base + 6;
            for (int step = 0; step < 6; step++) {
                int u = step - 3;
                int y = base + step + 1;
                builder.put(u, y - 1, STAIR_ROW, Material.STONE_BRICKS);
                builder.directional(u, y, STAIR_ROW, Material.STONE_BRICK_STAIRS, 1, 0);
                // Open the ceiling before a player's hitbox reaches the higher treads.
                if (step >= 2 && y < upperFloor) {
                    builder.put(u, upperFloor, STAIR_ROW, Material.AIR);
                }
            }
            for (int side : new int[]{-1, 1}) {
                for (int u = -2; u <= 2; u++) {
                    stairRail(builder, facing, u, upperFloor + 1, STAIR_ROW + side,
                            u > -2, u < 2, u == -2 ? -side : 0);
                }
            }
            if (upperFloor == 12) {
                stairRail(builder, facing, -2, upperFloor + 1, STAIR_ROW, false, false, -1, 1);
            }
        }

        for (int floor = -12; floor <= 12; floor += 6) {
            for (int u : new int[]{-4, 4}) {
                builder.lantern(u, floor + 5, STAIR_ROW, true);
            }
            builder.lantern(0, floor + 5, STAIR_ROW + 2, true);
        }
    }

    private static void stairRail(PlanBuilder builder, Facing facing, int u, int y, int v,
                                  boolean left, boolean right, int... inwardConnections) {
        MultipleFacing rail = (MultipleFacing) Bukkit.createBlockData(Material.SPRUCE_FENCE);
        rail.setFace(facing.direction(-1, 0), left);
        rail.setFace(facing.direction(1, 0), right);
        for (int inward : inwardConnections) {
            if (inward != 0) {
                rail.setFace(facing.direction(0, inward), true);
            }
        }
        builder.put(u, y, v, rail);
    }

    private static void furnishReception(PlanBuilder builder) {
        for (int u = -1; u <= 1; u++) {
            builder.put(u, 1, 5, Material.POLISHED_DEEPSLATE);
            for (int y = 1; y <= 3; y++) {
                builder.put(u, y, 9, u == 0 ? Material.POLISHED_ANDESITE : Material.STONE_BRICKS);
            }
        }
        builder.directional(0, 3, 8, Material.SPRUCE_WALL_SIGN, 0, -1);
        builder.put(-1, 2, 5, Material.BELL);
        builder.lantern(1, 2, 5, false);
        builder.put(4, 1, 6, Material.BOOKSHELF);
        builder.put(4, 1, 7, Material.BARREL);
        builder.put(0, 1, 4, Material.LIGHT_BLUE_CARPET);
        builder.lantern(3, 5, 4, true);
        builder.lantern(-3, 5, 4, true);
    }

    private static void furnishUpperFloors(PlanBuilder builder, boolean legacyBoards) {
        for (Rank rank : Rank.values()) {
            Point board = legacyLectern(rank);
            int side = Integer.signum(board.x());
            builder.lantern(board.x() - side, board.y() + 4, board.z(), true);
        }
        if (!legacyBoards) {
            builder.lantern(0, 17, 4, true);
        }
        builder.put(0, 7, 6, Material.CARTOGRAPHY_TABLE);
        builder.put(1, 7, 6, Material.BOOKSHELF);
        builder.lantern(1, 8, 6, false);
        for (int v = 5; v <= 8; v++) {
            builder.put(0, 13, v, Material.BLUE_CARPET);
        }
        for (int side : new int[]{-1, 1}) {
            builder.put(side * 2, 13, 5, Material.CHISELED_STONE_BRICKS);
            builder.put(side * 2, 14, 5, Material.PACKED_ICE);
            builder.put(side * 2, 15, 5, Material.BLUE_ICE);
            builder.lantern(side * 2, 16, 5, false);
        }
    }

    private static List<HallFixture> decorations() {
        List<HallFixture> fixtures = new ArrayList<>();

        // Reception: waiting bench and greenery on one side, guild records on the other.
        floorFixture(fixtures, -5, 1, 9, Material.SPRUCE_STAIRS);
        floorFixture(fixtures, -4, 1, 9, Material.SPRUCE_STAIRS);
        display(fixtures, -6, 1, 8, Material.SPRUCE_PLANKS, Material.POTTED_FERN);
        display(fixtures, 5, 1, 9, Material.BARREL, Material.LANTERN);
        display(fixtures, 5, 1, 5, Material.BOOKSHELF, Material.CHISELED_BOOKSHELF);
        display(fixtures, 6, 1, 5, Material.BOOKSHELF, Material.BOOKSHELF);
        for (int u = -1; u <= 1; u++) {
            floorFixture(fixtures, u, 1, 3, u == 0 ? Material.LIGHT_BLUE_CARPET : Material.CYAN_CARPET);
            if (u != 0) {
                floorFixture(fixtures, u, 1, 4, Material.CYAN_CARPET);
            }
        }

        // Cartography floor: an extended worktable, a map archive, and a supply bench.
        display(fixtures, -1, 7, 6, Material.SPRUCE_PLANKS, Material.POTTED_SPRUCE_SAPLING);
        display(fixtures, -5, 7, 9, Material.BOOKSHELF, Material.CHISELED_BOOKSHELF);
        display(fixtures, -6, 7, 9, Material.BARREL, Material.LANTERN);
        display(fixtures, 5, 7, 4, Material.BARREL, Material.POTTED_FERN);
        floorFixture(fixtures, 4, 7, 4, Material.SPRUCE_STAIRS);
        floorFixture(fixtures, 6, 7, 4, Material.DECORATED_POT);
        for (int v = 7; v <= 9; v++) {
            floorFixture(fixtures, 0, 7, v, Material.CYAN_CARPET);
        }

        // A- and S-rank chamber: frosted display plinths and a bordered aisle.
        display(fixtures, -4, 13, 4, Material.CHISELED_STONE_BRICKS, Material.AMETHYST_BLOCK);
        display(fixtures, 4, 13, 4, Material.CHISELED_STONE_BRICKS, Material.BLUE_ICE);
        display(fixtures, -5, 13, 9, Material.POLISHED_DEEPSLATE, Material.LANTERN);
        display(fixtures, 5, 13, 10, Material.POLISHED_DEEPSLATE, Material.POTTED_SPRUCE_SAPLING);
        floorFixture(fixtures, -6, 13, 9, Material.DECORATED_POT);
        floorFixture(fixtures, 6, 13, 11, Material.DECORATED_POT);
        for (int side : new int[]{-1, 1}) {
            for (int v = 5; v <= 8; v++) {
                floorFixture(fixtures, side, 13, v, Material.LIGHT_BLUE_CARPET);
            }
        }
        return List.copyOf(fixtures);
    }

    private static void floorFixture(List<HallFixture> fixtures, int u, int y, int v, Material material) {
        fixtures.add(new HallFixture(new Point(u, y, v), material, BlockFace.DOWN, floor(u, v, y - 1)));
    }

    private static void display(List<HallFixture> fixtures, int u, int y, int v, Material base, Material top) {
        floorFixture(fixtures, u, y, v, base);
        fixtures.add(new HallFixture(new Point(u, y + 1, v), top, BlockFace.DOWN, base));
    }

    private static List<HallFixture> serviceDecorations() {
        List<HallFixture> fixtures = new ArrayList<>();

        // Keg cellar: cap the barrel rack with a spruce shelf and light it at eye level.
        for (int v = 4; v <= 6; v++) {
            fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 2, v),
                    Material.SPRUCE_PLANKS, BlockFace.DOWN, Material.BARREL));
        }
        fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 3, 4),
                Material.DECORATED_POT, BlockFace.DOWN, Material.SPRUCE_PLANKS));
        fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 3, 6),
                Material.LANTERN, BlockFace.DOWN, Material.SPRUCE_PLANKS));
        display(fixtures, -3, SERVICE_Y, 4, Material.SPRUCE_PLANKS, Material.FLOWER_POT);

        // Pantry: a lit row of shelves over the existing dry-goods barrels.
        fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 2, 8),
                Material.POTTED_BROWN_MUSHROOM, BlockFace.DOWN, Material.SPRUCE_PLANKS));
        fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 2, 9),
                Material.LANTERN, BlockFace.DOWN, Material.SPRUCE_PLANKS));
        fixtures.add(new HallFixture(new Point(-6, SERVICE_Y + 2, 10),
                Material.DECORATED_POT, BlockFace.DOWN, Material.SPRUCE_PLANKS));
        fixtures.add(new HallFixture(new Point(-5, SERVICE_Y + 1, 10),
                Material.HAY_BLOCK, BlockFace.DOWN, Material.BARREL));
        fixtures.add(new HallFixture(new Point(-4, SERVICE_Y + 1, 10),
                Material.POTTED_RED_MUSHROOM, BlockFace.DOWN, Material.BARREL));
        return List.copyOf(fixtures);
    }

    private static FurnishingEdit kitchenEdit(int u, int height, int v, Material original, Material replacement) {
        return new FurnishingEdit(new Point(u, SERVICE_Y + height, v), original, replacement);
    }

    private static void buildServiceLevel(PlanBuilder builder, Facing facing) {
        int y = SERVICE_Y;
        divideHallway(builder, y, 11);
        roomDoor(builder, -1, y, 5);
        roomDoor(builder, -1, y, 8);
        roomDoor(builder, 1, y, 5);
        for (int u = -6; u <= -3; u++) {
            partition(builder, u, y, 7);
        }
        for (int u = 3; u <= 6; u++) {
            partition(builder, -u, y, 11);
            partition(builder, u, y, 11);
        }
        // A passage around the end of the guardrail connects the landing to the room hallway.
        for (Point column : PASSAGE) {
            for (int height = 0; height < 5; height++) {
                builder.put(column.x(), y + height, column.z(), Material.AIR);
            }
        }
        for (Point column : PASSAGE_WALLS) {
            partition(builder, column.x(), y, column.z());
        }
        for (int v : new int[]{4, 5, 6}) {
            builder.directional(-6, y, v, Material.BARREL, 1, 0);
            builder.directional(-6, y + 1, v, Material.BARREL, 1, 0);
        }
        for (int v = 8; v <= 10; v++) {
            builder.directional(-6, y, v, Material.BARREL, 1, 0);
            builder.put(-6, y + 1, v, Material.SPRUCE_PLANKS);
        }
        builder.put(-5, y, 10, Material.BARREL);
        builder.put(-4, y, 10, Material.BARREL);
        builder.put(6, y, 8, Material.CRAFTING_TABLE);
        builder.directional(6, y, 5, Material.SMOKER, -1, 0);
        builder.directional(6, y, 6, Material.FURNACE, -1, 0);
        builder.put(6, y, 9, Material.POLISHED_ANDESITE);
        builder.put(6, y, 10, Material.BARREL);
        for (FurnishingEdit edit : KITCHEN_COUNTER) {
            Point p = edit.position();
            if (edit.replacement() != Material.AIR) {
                builder.put(p.x(), p.y(), p.z(), edit.replacement());
            }
        }
        for (HallFixture fixture : SERVICE_DECORATIONS) {
            Point p = fixture.position();
            builder.put(p.x(), p.y(), p.z(), fixture.blockData(facing));
        }
        builder.lantern(0, y + 4, 5, true);
        builder.lantern(0, y + 4, 9, true);
        builder.lantern(-4, y + 4, 5, true);
        builder.lantern(-4, y + 4, 9, true);
        builder.lantern(4, y + 4, 5, true);
        builder.lantern(4, y + 4, 9, true);
    }

    private static List<HallFixture> roomDecorations() {
        List<HallFixture> fixtures = new ArrayList<>();
        floorFixture(fixtures, -4, QUARTERS_Y, 4, Material.BLUE_CARPET);
        floorFixture(fixtures, 4, QUARTERS_Y, 4, Material.LIGHT_BLUE_CARPET);
        floorFixture(fixtures, 4, QUARTERS_Y, 8, Material.CYAN_CARPET);
        fixtures.add(new HallFixture(new Point(-4, QUARTERS_Y + 1, 5),
                Material.LANTERN, BlockFace.DOWN, Material.BARREL));
        fixtures.add(new HallFixture(new Point(4, QUARTERS_Y + 1, 5),
                Material.LANTERN, BlockFace.DOWN, Material.BARREL));

        // Common room: keep the stair landing and bedroom corridor outside the furniture footprint.
        for (int u = 4; u <= 5; u++) {
            floorFixture(fixtures, u, QUARTERS_Y, 11, Material.SPRUCE_STAIRS);
            floorFixture(fixtures, u, QUARTERS_Y, 12, Material.CYAN_CARPET);
            floorFixture(fixtures, u, QUARTERS_Y, 13, Material.LIGHT_BLUE_CARPET);
        }
        display(fixtures, 6, QUARTERS_Y, 11, Material.BOOKSHELF, Material.POTTED_FERN);
        display(fixtures, 6, QUARTERS_Y, 13, Material.BARREL, Material.LANTERN);
        return List.copyOf(fixtures);
    }

    private static void buildQuarters(PlanBuilder builder, Facing facing) {
        int y = QUARTERS_Y;
        divideHallway(builder, y, 10);
        roomDoor(builder, -1, y, 4);
        roomDoor(builder, -1, y, 7);
        roomDoor(builder, 1, y, 4);
        roomDoor(builder, 1, y, 8);
        for (int u = 3; u <= 6; u++) {
            partition(builder, u, y, 6);
            partition(builder, u, y, 10);
        }
        for (int u = -6; u <= -3; u++) {
            partition(builder, u, y, 6);
            partition(builder, u, y, 9);
        }
        for (FormerDormitory room : FORMER_DORMITORIES) {
            builder.bed(-6, y, room.in(), Material.BLUE_BED);
        }
        builder.put(-4, y, 5, Material.BARREL);
        builder.put(-4, y, 8, Material.BARREL);
        builder.lantern(-4, y + 1, 8, false);
        builder.bed(5, y, 4, Material.LIGHT_BLUE_BED);
        builder.bed(5, y, 7, Material.CYAN_BED);
        builder.put(4, y, 5, Material.BARREL);
        for (FurnishingEdit edit : REAR_ROOM_SHELF) {
            Point p = edit.position();
            if (edit.replacement() != Material.AIR) {
                builder.put(p.x(), p.y(), p.z(), edit.replacement());
            }
        }
        for (HallFixture fixture : ROOM_DECORATIONS) {
            Point p = fixture.position();
            builder.put(p.x(), p.y(), p.z(), fixture.blockData(facing));
        }
        builder.put(4, y, 9, Material.BARREL);
        builder.lantern(4, y + 1, 9, false);
        builder.put(-4, y, 7, Material.CYAN_CARPET);
        builder.put(-3, y, 7, Material.LIGHT_BLUE_CARPET);
        builder.lantern(0, y + 4, 4, true);
        builder.lantern(0, y + 4, 8, true);
        builder.lantern(-4, y + 4, 4, true);
        builder.lantern(-4, y + 4, 7, true);
        builder.lantern(4, y + 4, 4, true);
        builder.lantern(5, y + 4, 8, true);
    }

    private static void divideHallway(PlanBuilder builder, int y, int back) {
        for (int side : new int[]{-1, 1}) {
            for (int v = 3; v <= back; v++) {
                partition(builder, side * 2, y, v);
            }
        }
    }

    private static void partition(PlanBuilder builder, int u, int y, int v) {
        for (int height = 0; height < 5; height++) {
            builder.put(u, y + height, v, partitionMaterial(height));
        }
    }

    private static Material partitionMaterial(int height) {
        return height == 3 ? Material.STRIPPED_SPRUCE_LOG : Material.STONE_BRICKS;
    }

    private static List<Point> servicePassageColumns(Hall hall) {
        return Stream.concat(PASSAGE.stream(), PASSAGE_WALLS.stream()).map(hall::at).toList();
    }

    private static void openExistingServicePassage(World world, Hall hall) {
        List<Point> columns = servicePassageColumns(hall);
        if (columns.stream().anyMatch(p -> !world.isChunkLoaded(p.x() >> 4, p.z() >> 4))) {
            return;
        }
        // Match the original dev.20 partitions and empty replacement spots before altering any blocks.
        for (int i = 0; i < columns.size(); i++) {
            for (int height = 0; height < 5; height++) {
                Material original = i < PASSAGE.size() ? partitionMaterial(height) : Material.AIR;
                if (!columnBlock(world, columns.get(i), height).getBlockData().equals(Bukkit.createBlockData(original))) {
                    return;
                }
            }
        }
        for (int i = 0; i < columns.size(); i++) {
            for (int height = 0; height < 5; height++) {
                Material revised = i < PASSAGE.size() ? Material.AIR : partitionMaterial(height);
                columnBlock(world, columns.get(i), height).setType(revised, false);
            }
        }
    }

    static java.util.Set<Point> formerBedPositions(Hall hall) {
        return FORMER_DORMITORIES.stream().flatMap(room -> Stream.of(room.foot(), room.head()))
                .map(hall::at).collect(java.util.stream.Collectors.toSet());
    }

    static List<Point> interiorUpdatePoints(Hall hall) {
        Stream<Point> rooms = FORMER_DORMITORIES.stream().flatMap(room -> Stream.of(room.foot(), room.head(), room.retainedFoot(), room.retainedHead(), room.sign()));
        Stream<Point> furnishings = Stream.concat(KITCHEN_COUNTER.stream(), REAR_ROOM_SHELF.stream())
                .map(FurnishingEdit::position);
        Stream<Point> interior = Stream.concat(rooms, furnishings).map(hall::at);
        Stream<Point> walls = servicePassageColumns(hall).stream().flatMap(base ->
                java.util.stream.IntStream.range(0, 5).mapToObj(h -> new Point(base.x(), base.y() + h, base.z())));
        Stream<Point> columns = Stream.concat(walls, Stream.of(hall.at(hall.layout().receptionist)));
        return Stream.concat(columns, interior).toList();
    }

    static void updateInterior(World world, Hall hall, java.util.function.Predicate<List<Point>> allowed) {
        if (!isLoaded(world, hall.at(hall.layout().receptionist))) return;
        var markers = markerChunk(world, hall).getPersistentDataContainer();
        if (markers.has(interiorMarker(hall))) return;
        var points = interiorUpdatePoints(hall);
        if (points.stream().anyMatch(p -> !isLoaded(world, p)) || !allowed.test(points)) return;
        openExistingServicePassage(world, hall);
        applyFurnishingEdits(world, hall, KITCHEN_COUNTER);
        applyFurnishingEdits(world, hall, REAR_ROOM_SHELF);
        for (FormerDormitory room : FORMER_DORMITORIES) {
            convertDormitory(world, hall, room);
        }
        markInteriorCurrent(world, hall);
    }

    static void markInteriorCurrent(World world, Hall hall) {
        markerChunk(world, hall).getPersistentDataContainer().set(interiorMarker(hall),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
    }

    static void clearInteriorMarker(World world, Hall hall) {
        markerChunk(world, hall).getPersistentDataContainer().remove(interiorMarker(hall));
    }

    private static org.bukkit.Chunk markerChunk(World world, Hall hall) {
        return HallBuilder.block(world, hall.at(hall.layout().receptionist)).getChunk();
    }

    private static org.bukkit.NamespacedKey interiorMarker(Hall hall) {
        return MarkAndMantle.guildKey("frostline_interior/" + hall.id());
    }

    private static void applyFurnishingEdits(World world, Hall hall, List<FurnishingEdit> edits) {
        for (FurnishingEdit edit : edits) {
            Point p = hall.at(edit.position());
            if (!isLoaded(world, p)
                    || !HallBuilder.block(world, p).getBlockData().equals(Bukkit.createBlockData(edit.original()))) {
                return;
            }
        }
        for (FurnishingEdit edit : edits) {
            HallBuilder.block(world, hall.at(edit.position())).setType(edit.replacement(), false);
        }
    }

    private static void convertDormitory(World world, Hall hall, FormerDormitory room) {
        Point footPoint = hall.at(room.foot());
        Point headPoint = hall.at(room.head());
        Point signPoint = hall.at(room.sign());
        if (!isLoaded(world, footPoint) || !isLoaded(world, headPoint) || !isLoaded(world, signPoint)) {
            return;
        }
        Block foot = HallBuilder.block(world, footPoint);
        Block head = HallBuilder.block(world, headPoint);
        BlockFace facing = hall.facing().direction(0, 1);
        Block signBlock = HallBuilder.block(world, signPoint);
        if (signBlock.getType() != Material.SPRUCE_WALL_SIGN || !(signBlock.getState() instanceof Sign sign)
                || !(sign.getBlockData() instanceof org.bukkit.block.data.Directional shape)
                || shape.getFacing() != hall.facing().direction(1, 0)
                || !HallMetadata.generatedSign(sign, List.of("", room.oldName()))
                || !isOriginalBedPart(HallBuilder.block(world, hall.at(room.retainedFoot())), Bed.Part.FOOT, facing)
                || !isOriginalBedPart(HallBuilder.block(world, hall.at(room.retainedHead())), Bed.Part.HEAD, facing)
                || !isOriginalBedPart(foot, Bed.Part.FOOT, facing) || !isOriginalBedPart(head, Bed.Part.HEAD, facing)) {
            return;
        }
        sign.getSide(Side.FRONT).line(1, Component.text(room.newName()));
        if (sign.update(false, false)) {
            foot.setType(Material.AIR, false);
            head.setType(Material.AIR, false);
        }
    }

    private static boolean isOriginalBedPart(Block block, Bed.Part part, BlockFace facing) {
        return block.getType() == Material.BLUE_BED
                && block.getBlockData() instanceof Bed bed && bed.getPart() == part && bed.getFacing() == facing
                && !bed.isOccupied()
                && (!(block.getState() instanceof TileState state) || state.getPersistentDataContainer().isEmpty());
    }

    private static boolean isLoaded(World world, Point p) {
        return world.isChunkLoaded(p.x() >> 4, p.z() >> 4);
    }

    private static Block columnBlock(World world, Point column, int height) {
        return world.getBlockAt(column.x(), column.y() + height, column.z());
    }

    private static void roomDoor(PlanBuilder builder, int side, int y, int v) {
        builder.door(side * 2, y, v, Material.SPRUCE_DOOR, -side, 0, Door.Hinge.LEFT);
        builder.directional(side, y + 2, v, Material.SPRUCE_WALL_SIGN, -side, 0);
    }

    private static void buildCrown(PlanBuilder builder) {
        for (int u = -7; u <= 7; u++) {
            for (int v = 2; v <= 15; v++) {
                if (!inside(u, v) || !edge(u, v)) {
                    continue;
                }
                builder.put(u, 19, v, Material.STONE_BRICKS);
                if ((u + v) % 3 == 0) {
                    builder.put(u, 20, v, Material.PACKED_ICE);
                    builder.put(u, 21, v, Material.POLISHED_ANDESITE_SLAB);
                } else {
                    builder.put(u, 20, v, Material.STONE_BRICK_SLAB);
                }
            }
        }
        for (int u : new int[]{-4, 4}) {
            for (int v : new int[]{5, 12}) {
                builder.lantern(u, 19, v, false);
            }
        }
        builder.put(0, 19, 8, Material.CHISELED_STONE_BRICKS);
        builder.put(0, 20, 8, Material.PACKED_ICE);
        builder.put(0, 21, 8, Material.BLUE_ICE);
    }

    static void labelRooms(Map<Point, List<String>> labels, Hall hall) {
        labels.put(hall.at(new Point(-1, -3, 5)), List.of("", "Keg Cellar"));
        labels.put(hall.at(new Point(-1, -3, 8)), List.of("", "Pantry"));
        labels.put(hall.at(new Point(1, -3, 5)), List.of("", "Kitchen"));
        for (FormerDormitory room : FORMER_DORMITORIES) {
            labels.put(hall.at(room.sign()), List.of("", room.newName()));
        }
        labels.put(hall.at(new Point(1, -9, 4)), List.of("", "Private Room I"));
        labels.put(hall.at(new Point(1, -9, 8)), List.of("", "Private Room II"));
    }
}
