package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.HallObstructions.Entry;
import com.iruixos.markandmantle.HallRemoval.Change;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.BoundingBox;

/** A retrofit never owns a board, an old inventory, an NPC or a recycling mount. */
final class HallUpgrade {
  final Hall next;
  final HallRemoval.Record record;
  private final Map<Point, BlockData> drawing;
  private final Map<Point, Change> edits;

  private HallUpgrade(Hall next, HallRemoval.Record record, Map<Point, BlockData> drawing)
      throws IOException {
    this.next = next;
    this.record = record;
    this.drawing = drawing;
    edits = new LinkedHashMap<>();
    for (Change change : record.expansion()) {
      if (!drawing.containsKey(change.point()) || edits.put(change.point(), change) != null)
        throw new IOException("Invalid hall expansion at " + change.point());
    }
    if (edits.isEmpty()) throw new IOException("Missing hall expansion for " + next.id());
  }

  static BoundingBox bounds(Hall hall) {
    var e = hall.layout().extent();
    return HallSiteChecks.bounds(
        java.util.List.of(
            hall.at(new Point(e.left(), e.low(), e.front())),
            hall.at(new Point(e.right(), e.high(), e.rear()))));
  }

  static HallUpgrade plan(World world, Hall hall, HallRemoval.Record original, HallWork work)
      throws IOException {
    if (!hall.needsExpansion()) throw new IOException("This hall is already current.");
    Hall next = hall.expanded();
    var drawing = work.main(() -> HallExpansion.of(hall.layout()).edits(next));
    if (original.structureVersion() == next.structureVersion()) {
      // Never take a new snapshot of a partially built hall.
      return new HallUpgrade(next, original, drawing);
    }
    var template = work.main(() -> HallBuilder.originalPlan(hall));
    var generated = new HashMap<Point, String>();
    for (var change : original.changes()) generated.put(change.point(), change.generated());
    var before = new LinkedHashMap<Point, String>();
    var changes = new LinkedHashMap<Point, BlockData>();
    var conflicts = new ArrayList<Entry>();
    work.each(
        drawing.entrySet(),
        () -> {},
        cell -> {
          Point p = cell.getKey();
          Block block = HallBuilder.block(world, p);
          BlockData actual = block.getBlockData();
          BlockData desired = cell.getValue();
          if (matches(actual, desired)) return;
          String source = actual.getAsString();
          // Refuse even empty player containers. Legacy template matching is used only for
          // unrecorded stock cells and later stock additions to the historic layout.
          changes.put(p, desired);
          if (!actual.getMaterial().isAir() && block.getState() instanceof TileState) {
            conflicts.add(Entry.block(p, actual, desired, "container or block entity"));
            return;
          }
          var stock = template.get(p);
          String built = generated.get(p);
          boolean owned =
              built != null && HallRemoval.sameShape(source, built)
                  || stock != null && HallRemoval.sameShape(source, stock.getAsString());
          if (!owned) {
            String reason = HallBuilder.obstruction(hall, p, actual, desired);
            if (reason != null) conflicts.add(Entry.block(p, actual, desired, reason));
          }
          before.put(p, source);
        });
    if (!conflicts.isEmpty()) {
      work.step(() -> requireClear(world, next, drawing, changes, conflicts));
    }
    if (changes.isEmpty()) throw new IOException("No original hall to expand at " + hall.id());
    var layer = HallRemoval.describe(next, changes, before, work);
    return new HallUpgrade(next, original.expand(layer), drawing);
  }

  private static void requireClear(
      World world,
      Hall next,
      Map<Point, BlockData> drawing,
      Map<Point, ?> edits,
      List<Entry> conflicts)
      throws HallObstructions {
    HallSiteChecks.visitOccupants(
        world,
        bounds(next),
        edits,
        null,
        (entity, point) ->
            conflicts.add(Entry.entity(point, entity.getType().name(), drawing.get(point))));
    if (!conflicts.isEmpty()) throw new HallObstructions(world, next, conflicts);
  }

  void clear(World world) throws HallObstructions {
    requireClear(world, next, drawing, edits, new ArrayList<>());
  }

  // Check every cell before taking the first step. After a crash each edit must be either its
  // captured source or its verified result. An empty plan cell can never authorize a new cut.
  void check(World world, HallWork work, boolean complete) throws IOException {
    var conflicts = new ArrayList<Entry>();
    work.each(
        drawing.entrySet(),
        () -> {},
        cell -> {
          var p = cell.getKey();
          var block = HallBuilder.block(world, p);
          var actual = block.getBlockData();
          var change = edits.get(p);
          if (change == null) {
            if (!matches(actual, cell.getValue()))
              conflicts.add(
                  Entry.changed(p, actual, cell.getValue(), cell.getValue().getAsString()));
          } else {
            if (!change.generated().equals(cell.getValue().getAsString()))
              throw new IOException("Saved expansion differs from the hall drawing at " + p);
            if (!installed(block, actual, change)
                && (complete || !untouched(block, actual, change)))
              conflicts.add(Entry.changed(p, actual, cell.getValue(), change.before()));
          }
        });
    if (!conflicts.isEmpty()) work.step(() -> requireClear(world, next, drawing, edits, conflicts));
  }

  void apply(World world, HallWork work, HallWork.Action guard) throws IOException {
    var labels = HallBuilder.signLabels(next);
    var style = next.layout().style;
    var flags = work.main(() -> HallExpansion.of(next.layout()).flags(next));
    var ordered = new ArrayList<>(edits.values());
    // The nine cistern sources are filled only after the liner and all four walls exist.
    ordered.sort(java.util.Comparator.comparing(c -> c.generated().startsWith("minecraft:water")));
    work.each(
        ordered,
        guard,
        change -> {
          Point p = change.point();
          Block block = HallBuilder.block(world, p);
          var actual = block.getBlockData();
          if (installed(block, actual, change)) return;
          if (!untouched(block, actual, change))
            throw new HallObstructions(
                world, next, List.of(Entry.changed(p, actual, drawing.get(p), change.before())));
          BlockData shape = drawing.get(p);
          if (flags.contains(p)) {
            style.placeCrest(block, shape);
          } else if (labels.containsKey(p)) {
            var sign = (org.bukkit.block.Sign) shape.createBlockState().copy(block.getLocation());
            HallBuilder.label(sign, labels.get(p));
            if (!sign.update(true, false))
              throw new IOException("Could not label hall sign at " + p);
          } else {
            block.setBlockData(shape, false);
          }
          if (!installed(block, block.getBlockData(), change))
            throw new IOException("Could not verify the new hall block at " + p);
        });
  }

  private static boolean matches(BlockData actual, BlockData desired) {
    return actual.equals(desired) || actual.getMaterial().isAir() && desired.getMaterial().isAir();
  }

  private static boolean untouched(Block block, BlockData actual, Change change) {
    return actual.getAsString().equals(change.before())
        && (actual.getMaterial().isAir() || !(block.getState() instanceof TileState));
  }

  private static boolean installed(Block block, BlockData actual, Change change) {
    return HallRemoval.sameShape(actual.getAsString(), change.generated())
        && (change.metadata().isEmpty()
            || change.metadata().equals(HallMetadata.fingerprint(block.getState())));
  }
}
