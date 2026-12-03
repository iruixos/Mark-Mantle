package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Banner;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lectern;
import org.bukkit.block.Sign;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.block.data.BlockData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;

/** The exact old/new blueprint delta is also used to interpret undo records from before the move. */
final class HallBoardUpdate {
    final Hall oldHall;
    final Hall newHall;
    final Map<Point, Edit> edits;

    HallBoardUpdate(Hall hall) {
        oldHall = hall.withBoardVersion(1);
        newHall = hall.withBoardVersion(2);
        edits = edits(oldHall, newHall);
    }

    static NamespacedKey marker(Hall hall) {
        return MarkAndMantle.guildKey(hall.layout().id + "_boards/" + hall.id() + "/pending");
    }

    static PersistentDataContainer markers(World world, Hall oldHall) {
        return HallBuilder.block(world, oldHall.lectern(Rank.S)).getChunk().getPersistentDataContainer();
    }

    Point conflict(World world, boolean resuming) {
        for (var entry : edits.entrySet()) {
            BlockState state = HallBuilder.block(world, entry.getKey()).getState();
            Edit edit = entry.getValue();
            if (edit.previous.matches(state, oldHall)) continue;
            // dev.21 Frostline moved boards without a marker. A killed update can leave both
            // layouts in one tower, including a lectern whose block was placed before its book.
            if (oldHall.layout() == HallLayout.FROSTLINE && (edit.previous.emptyLectern(state)
                    || edit.replacement.emptyLectern(state) || edit.replacement.matches(state, newHall))) continue;
            if (resuming && (edit.replacement.matches(state, newHall) || edit.intermediate(state))) continue;
            return entry.getKey();
        }
        return null;
    }

    void verifyApplied(World world) {
        for (var entry : edits.entrySet()) {
            if (!entry.getValue().replacement.matches(HallBuilder.block(world, entry.getKey()).getState(), newHall))
                throw new IllegalStateException("Board update differs at " + entry.getKey());
        }
    }

    void apply(World world) {
        for (var entry : edits.entrySet()) {
            var block = HallBuilder.block(world, entry.getKey());
            BoardBlock board = entry.getValue().replacement;
            if (board.matches(block.getState(), newHall)) continue;
            block.setBlockData(board.data(), false);
            if (board.book() != null) HallBuilder.stockBoard(world, newHall, board.book());
            if (board.sign() != null) HallBuilder.sign(world, entry.getKey(), "", board.sign() + "-Rank", "Bounties");
            if (!board.matches(block.getState(), newHall)) throw new IllegalStateException("Board update failed at " + entry.getKey());
        }
    }

    record BoardBlock(BlockData data, Rank book, Rank sign) {
        boolean emptyLectern(BlockState state) {
            return book != null && state instanceof Lectern lectern && lectern.getSnapshotInventory().getItem(0) == null
                    && matchesShape(state) && HallMetadata.fingerprint(state) != null;
        }

        private boolean matchesShape(BlockState state) {
            BlockData actual = state.getBlockData();
            if (actual instanceof org.bukkit.block.data.type.Lectern lectern) {
                lectern.setHasBook(false);
                lectern.setPowered(false);
            }
            return data.getMaterial().isAir() ? state.getType().isAir() : data.equals(actual);
        }

        boolean matches(BlockState state, Hall hall) {
            if (!matchesShape(state) || HallMetadata.fingerprint(state) == null) return false;
            if (state instanceof Banner banner) return banner.getPatterns().isEmpty();
            if (book != null) {
                var item = ((Lectern) state).getSnapshotInventory().getItem(0);
                return HallBuilder.boardBook(hall, book).equals(item);
            }
            if (sign != null) {
                return isBoardSign((Sign) state, sign);
            }
            return true;
        }
    }

    record Edit(BoardBlock previous, BoardBlock replacement) {
        // A stop can persist the new tile's block data before its book or label.
        boolean intermediate(BlockState state) {
            if (replacement.emptyLectern(state)) return true;
            if (replacement.sign() == null || !(state instanceof Sign sign)
                    || !state.getBlockData().equals(replacement.data())) return false;
            String actual = HallMetadata.fingerprint(sign);
            return actual != null && (actual.equals(HallMetadata.fingerprint(replacement.data().createBlockState()))
                    || previous.sign() != null && isBoardSign(sign, previous.sign()));
        }
    }

    private static Map<Point, Edit> edits(Hall old, Hall updated) {
        var oldBlueprint = HallBuilder.blueprint(old);
        var newBlueprint = HallBuilder.blueprint(updated);
        var points = new LinkedHashSet<>(oldBlueprint.keySet());
        points.addAll(newBlueprint.keySet());
        Map<Point, Edit> edits = new LinkedHashMap<>();
        BlockData air = Bukkit.createBlockData(Material.AIR);
        for (Point point : points) {
            BlockData before = oldBlueprint.getOrDefault(point, air);
            BlockData after = newBlueprint.getOrDefault(point, air);
            if (!before.equals(after)) {
                edits.put(point, new Edit(boardBlock(old, point, before), boardBlock(updated, point, after)));
            }
        }
        for (Rank rank : Rank.values()) {
            addTileEdit(edits, old, updated, oldBlueprint, newBlueprint, updated.lectern(rank));
            addTileEdit(edits, old, updated, oldBlueprint, newBlueprint, updated.rankSign(rank));
        }
        return edits;
    }

    private static void addTileEdit(Map<Point, Edit> edits, Hall old, Hall updated, Map<Point, BlockData> oldBlueprint,
                                    Map<Point, BlockData> newBlueprint, Point point) {
        if (!edits.containsKey(point)) {
            BoardBlock before = boardBlock(old, point, oldBlueprint.get(point));
            BoardBlock after = boardBlock(updated, point, newBlueprint.get(point));
            if (!Objects.equals(before, after)) {
                edits.put(point, new Edit(before, after));
            }
        }
    }

    private static BoardBlock boardBlock(Hall hall, Point point, BlockData data) {
        for (Rank rank : Rank.values()) {
            if (hall.lectern(rank).equals(point)) {
                return new BoardBlock(data, rank, null);
            }
            if (hall.rankSign(rank).equals(point)) {
                return new BoardBlock(data, null, rank);
            }
        }
        return new BoardBlock(data, null, null);
    }

    static boolean isBoardSign(Sign sign, Rank rank) {
        return HallMetadata.generatedSign(sign, java.util.List.of("", rank + "-Rank", "Bounties"));
    }
}
