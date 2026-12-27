package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.iruixos.markandmantle.FixtureServer.check;
import static org.bukkit.Material.*;

final class BadlandsTerrainCheck {
    private static final Set<Material> STRATA = Set.of(WHITE_TERRACOTTA, ORANGE_TERRACOTTA,
            YELLOW_TERRACOTTA, BROWN_TERRACOTTA, RED_TERRACOTTA, LIGHT_GRAY_TERRACOTTA);

    private static Method method(String name, Class<?>... parameters) throws Exception {
        Method method = BountyStructures.class.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static void classification(BoardWorld board) throws Exception {
        Method ground = method("ground", Block.class);
        Method cuttable = method("cuttable", Block.class);
        Block block = board.block(new Point(0, 125, 0));
        for (Biome biome : List.of(Biome.BADLANDS, Biome.ERODED_BADLANDS, Biome.WOODED_BADLANDS,
                Biome.PLAINS, Biome.DESERT, Biome.RIVER, Biome.STONY_PEAKS)) {
            board.biome = biome;
            for (Material type : Material.values()) {
                if (!type.name().endsWith("TERRACOTTA") || type.isLegacy()) continue;
                boolean terrain = type == TERRACOTTA || STRATA.contains(type);
                block.setType(type);
                String context = type + " in " + biome.getKey();
                check(ground.invoke(null, block).equals(terrain), "foundation: " + context);
                check(cuttable.invoke(null, block).equals(terrain), "cut: " + context);
                check(BountyStructures.natural(block) == terrain, "safety buffer: " + context);
            }
        }
        board.biome = Biome.WARM_OCEAN;
        for (boolean wet : List.of(true, false)) {
            var pickle = (Waterlogged) board.data(SEA_PICKLE);
            pickle.setWaterlogged(wet);
            block.setBlockData(pickle);
            check(BountyStructures.natural(block) == wet, "sea pickle buffer eligibility, waterlogged=" + wet);
            check(ground.invoke(null, block).equals(false) && cuttable.invoke(null, block).equals(false), "sea pickle grading");
        }
        for (Material type : List.of(WATER, COAL_ORE, TORCH, DARK_OAK_PLANKS, DARK_OAK_SLAB, RAIL, COBWEB)) {
            block.setType(type);
            check(ground.invoke(null, block).equals(type == COAL_ORE), "foundation: " + type);
            check(cuttable.invoke(null, block).equals(false), "cut: " + type);
            check(BountyStructures.natural(block) == (type == WATER || type == COAL_ORE), "safety buffer: " + type);
        }
    }

    @SuppressWarnings("unchecked")
    private static void gradeCamp(BoardWorld board) throws Exception {
        // The two patches at x=6 exercise the sloping apron outside the A-rank footprint.
        for (int x = -9; x <= 9; x++) {
            for (int z = -9; z <= 9; z++) {
                board.block(new Point(x, 125, z)).setType(ORANGE_TERRACOTTA);
            }
        }
        for (int x : List.of(0, 6)) {
            board.block(new Point(x, 125, 1)).setType(WHITE_TERRACOTTA);
            board.block(new Point(x, 126, 1)).setType(RED_TERRACOTTA);
            board.block(new Point(x, 127, 1)).setType(YELLOW_TERRACOTTA);
            board.block(new Point(x, 125, -1)).setType(AIR);
            board.block(new Point(x, 123, -1)).setType(BROWN_TERRACOTTA);
        }
        var plugin = new MarkAndMantle();
        plugin.getConfig().set("bounties.structures.barrel-loot.enabled", false);
        // Grading a proposed site uses the world and structure settings before any guild record is needed.
        var structures = new BountyStructures(plugin, null);
        Object grade = method("grade", World.class, int.class, int.class, Rank.class, boolean.class)
                .invoke(structures, board.world, 0, 0, Rank.A, true);
        method("grade", World.class, int.class, int.class, Rank.class, boolean.class).invoke(structures, board.world, 0, 0, Rank.S, true);
        Map<Point, BlockData> edits = (Map<Point, BlockData>) grade.getClass().getDeclaredMethod("edits").invoke(grade);
        check(edits.get(new Point(0, 126, 1)).getMaterial() == AIR, "footprint cut");
        check(!edits.containsKey(new Point(0, 125, 1)), "leave the exposed white footprint layer intact");
        check(edits.get(new Point(6, 127, 1)).getMaterial() == AIR, "apron cut");
        check(!edits.containsKey(new Point(6, 126, 1)), "leave the exposed red apron layer intact");
        check(edits.get(new Point(0, 125, -1)).getMaterial() == BROWN_TERRACOTTA, "footprint fill");
        check(edits.get(new Point(6, 124, -1)).getMaterial() == BROWN_TERRACOTTA, "apron fill");
    }

    public static void main(String[] args) throws Exception {
        var board = new BoardWorld();
        classification(board);
        board.biome = Biome.STONY_PEAKS;
        gradeCamp(board);
        System.out.println("PASS terracotta across biome boundaries, sea pickle and build indicators, "
                + "and graded camp and tower foundations outside badlands");
    }
}
