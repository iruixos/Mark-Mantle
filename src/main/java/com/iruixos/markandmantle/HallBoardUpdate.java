package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallObstructions.Entry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Banner;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.Lectern;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * The exact old/new blueprint delta is also used to interpret undo records from before the move.
 */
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
    return HallBuilder.block(world, oldHall.lectern(Rank.S))
        .getChunk()
        .getPersistentDataContainer();
  }

  Point conflict(World world, boolean resuming) {
    for (var entry : edits.entrySet()) {
      BlockState state = HallBuilder.block(world, entry.getKey()).getState();
      Edit edit = entry.getValue();
      if (edit.previous.matches(state, oldHall)) continue;
      // dev.21 Frostline moved boards without a marker. A killed update can leave both
      // layouts in one tower, including a lectern whose block was placed before its book.
      if (oldHall.layout() == HallLayout.FROSTLINE
          && (edit.previous.emptyLectern(state)
              || edit.replacement.emptyLectern(state)
              || edit.replacement.matches(state, newHall))) continue;
      if (resuming && (edit.replacement.matches(state, newHall) || edit.intermediate(state)))
        continue;
      return entry.getKey();
    }
    return null;
  }

  // The Stonewatch move has its own preflight. Only its actual edits, supports
  // and reading positions matter, even when a previous roof repair is blocked.
  void survey(World world, boolean resuming) throws HallObstructions {
    var conflicts = new ArrayList<Entry>();
    var bounds = HallSiteChecks.bounds(edits.keySet());
    HallSiteChecks.visitOccupants(
        world,
        bounds,
        edits,
        null,
        (entity, point) ->
            conflicts.add(
                Entry.entity(point, entity.getType().name(), edits.get(point).replacement.data())));
    for (var entry : edits.entrySet()) {
      Point p = entry.getKey();
      var state = HallBuilder.block(world, p).getState();
      Edit edit = entry.getValue();
      if (!safeToMove(state, edit, resuming)) {
        String expected = edit.previous.data().getMaterial().name();
        if (edit.previous.book() != null) expected = edit.previous.book() + "-rank guild book";
        if (edit.previous.sign() != null) expected = edit.previous.sign() + "-rank guild sign";
        conflicts.add(
            Entry.block(
                p,
                state.getBlockData(),
                edit.replacement.data(),
                "station move expected " + expected));
      }
      if (edit.replacement.data().getMaterial() == Material.DARK_OAK_PLANKS)
        floor(world, p, conflicts);
    }
    for (Rank rank : Rank.values()) {
      Point book = newHall.lectern(rank);
      BlockFace front = newHall.rankSignFacing(rank);
      Point reader = new Point(book.x() + front.getModX(), book.y(), book.z() + front.getModZ());
      floor(world, book, conflicts);
      floor(world, reader, conflicts);
      if (rank == Rank.D || rank == Rank.C) floor(world, newHall.rankSign(rank), conflicts);
      // The desk lamp at S is retired by the move itself. Anything else
      // over the pages or in the reader's way must stay untouched.
      Point above = new Point(book.x(), book.y() + 1, book.z());
      if (!edits.containsKey(above)) {
        var block = HallBuilder.block(world, above);
        if (!block.isPassable() || block.isLiquid())
          conflicts.add(
              Entry.block(
                  above,
                  block.getBlockData(),
                  Bukkit.createBlockData(Material.AIR),
                  "clear space above the " + rank + "-rank book"));
      }
      for (int up = 0; up <= 1; up++) {
        Point p = new Point(reader.x(), reader.y() + up, reader.z());
        var block = HallBuilder.block(world, p);
        if (block.isPassable() && !block.isLiquid()
            || up == 0 && Tag.WOOL_CARPETS.isTagged(block.getType())) continue;
        conflicts.add(
            Entry.block(
                p,
                block.getBlockData(),
                Bukkit.createBlockData(Material.AIR),
                "clear standing room at the " + rank + "-rank lectern"));
      }
    }
    if (!conflicts.isEmpty()) throw new HallObstructions(world, oldHall, conflicts);
  }

  private static void floor(World world, Point feet, List<Entry> conflicts) {
    Point p = new Point(feet.x(), feet.y() - 1, feet.z());
    var actual = HallBuilder.block(world, p).getBlockData();
    if (!actual.isFaceSturdy(BlockFace.UP, BlockSupport.FULL)) {
      conflicts.add(
          new Entry(
              p,
              actual.getMaterial().name(),
              "SOLID FLOOR",
              "support for the station or its reader",
              actual.getMaterial() == Material.LIGHT,
              actual.getAsString()));
    }
  }

  private boolean safeToMove(BlockState state, Edit edit, boolean resuming) {
    // The owner may already have removed the library shelves or the desk lamp.
    return state.getType().isAir()
        || edit.previous.matches(state, oldHall)
        || resuming
            && (edit.replacement.matches(state, newHall)
                || edit.previous.emptyLectern(state)
                || edit.intermediate(state));
  }

  void verifyApplied(World world) {
    for (var entry : edits.entrySet()) {
      if (!entry
          .getValue()
          .replacement
          .matches(HallBuilder.block(world, entry.getKey()).getState(), newHall))
        throw new IllegalStateException("Board update differs at " + entry.getKey());
    }
  }

  void apply(World world) {
    var ordered = new ArrayList<>(edits.entrySet());
    if (oldHall.needsBoardMove()) {
      // Retire the lamps before replacing their tables and shelves. Even a
      // physics-free lectern update can detach decorations above it.
      ordered.sort(
          java.util.Comparator.comparingInt(
              e ->
                  e.getValue().replacement.data().getMaterial().isAir()
                      ? -e.getKey().y() + oldHall.floor()
                      : e.getKey().y() - oldHall.floor()));
    }
    for (var entry : ordered) {
      var block = HallBuilder.block(world, entry.getKey());
      BoardBlock board = entry.getValue().replacement;
      var state = block.getState();
      if (board.matches(state, newHall)) continue;
      if (oldHall.needsBoardMove()) {
        // Recheck after each preceding block change. Paper otherwise drops a
        // removed lectern's book into the aisle, even with physics disabled.
        if (!safeToMove(state, entry.getValue(), true))
          throw new IllegalStateException("Station changed at " + entry.getKey());
        if (state instanceof Lectern lectern && board.book() == null) {
          lectern.getSnapshotInventory().clear();
          if (!lectern.update(false, false))
            throw new IllegalStateException("Could not retire guild book at " + entry.getKey());
        }
      }
      block.setBlockData(board.data(), false);
      if (board.book() != null) HallBuilder.stockBoard(world, newHall, board.book());
      if (board.sign() != null)
        HallBuilder.sign(world, entry.getKey(), "", board.sign() + "-Rank", "Bounties");
      if (!board.matches(block.getState(), newHall))
        throw new IllegalStateException("Board update failed at " + entry.getKey());
    }
  }

  record BoardBlock(BlockData data, Rank book, Rank sign) {
    boolean emptyLectern(BlockState state) {
      return book != null
          && state instanceof Lectern lectern
          && lectern.getSnapshotInventory().getItem(0) == null
          && matchesShape(state)
          && HallMetadata.fingerprint(state) != null;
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
      if (replacement.sign() == null
          || !(state instanceof Sign sign)
          || !state.getBlockData().equals(replacement.data())) return false;
      String actual = HallMetadata.fingerprint(sign);
      return actual != null
          && (actual.equals(HallMetadata.fingerprint(replacement.data().createBlockState()))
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
        edits.put(
            point, new Edit(boardBlock(old, point, before), boardBlock(updated, point, after)));
      }
    }
    for (Rank rank : Rank.values()) {
      addTileEdit(edits, old, updated, oldBlueprint, newBlueprint, updated.lectern(rank));
      addTileEdit(edits, old, updated, oldBlueprint, newBlueprint, updated.rankSign(rank));
    }
    return edits;
  }

  private static void addTileEdit(
      Map<Point, Edit> edits,
      Hall old,
      Hall updated,
      Map<Point, BlockData> oldBlueprint,
      Map<Point, BlockData> newBlueprint,
      Point point) {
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
