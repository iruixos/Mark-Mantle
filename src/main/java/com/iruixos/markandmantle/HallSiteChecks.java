package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.util.Map;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/** The edit set includes excavation, foundations and fixtures outside the main facade. */
final class HallSiteChecks {
  private HallSiteChecks() {}

  static String coordinates(int x, int y, int z) {
    return "(" + x + ", " + y + ", " + z + ")";
  }

  static String blockRange(BoundingBox box) {
    var min = box.getMin();
    return coordinates(min.getBlockX(), min.getBlockY(), min.getBlockZ())
        + " to "
        + coordinates(
            (int) Math.ceil(box.getMaxX()) - 1,
            (int) Math.ceil(box.getMaxY()) - 1,
            (int) Math.ceil(box.getMaxZ()) - 1);
  }

  static BoundingBox bounds(HallBuilder.Plan plan) {
    return bounds(plan.edits().keySet());
  }

  static BoundingBox bounds(Iterable<Point> points) {
    BoundingBox bounds = null;
    for (Point p : points) {
      if (bounds == null)
        bounds = new BoundingBox(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1);
      else bounds.union(p.x(), p.y(), p.z()).union(p.x() + 1, p.y() + 1, p.z() + 1);
    }
    if (bounds == null) throw new IllegalArgumentException("This hall has no block edits.");
    return bounds;
  }

  static void occupants(World world, BoundingBox volume, Map<Point, ?> edits) {
    occupants(world, volume, edits, null);
  }

  static void occupants(World world, BoundingBox volume, Map<Point, ?> edits, Player previewer) {
    visitOccupants(
        world,
        volume,
        edits,
        previewer,
        (entity, point) -> {
          throw new IllegalArgumentException(
              entity.getType()
                  + " occupies the planned edit at "
                  + point.x()
                  + ", "
                  + point.y()
                  + ", "
                  + point.z()
                  + ".");
        });
  }

  static void visitOccupants(
      World world,
      BoundingBox volume,
      Map<Point, ?> edits,
      Player previewer,
      java.util.function.BiConsumer<org.bukkit.entity.Entity, Point> visitor) {
    for (int x = volume.getMin().getBlockX() >> 4; x <= (int) (volume.getMaxX() - 1) >> 4; x++) {
      for (int z = volume.getMin().getBlockZ() >> 4; z <= (int) (volume.getMaxZ() - 1) >> 4; z++) {
        var chunk = world.getChunkAt(x, z);
        if (!chunk.isEntitiesLoaded()) chunk.getEntities();
      }
    }
    occupants:
    for (var entity : world.getNearbyEntities(volume)) {
      if (entity.equals(previewer)) continue;
      BoundingBox box = entity.getBoundingBox();
      if (!box.overlaps(volume)) continue;
      box = box.clone().intersection(volume);
      for (int x = box.getMin().getBlockX(); x < box.getMaxX(); x++) {
        for (int z = box.getMin().getBlockZ(); z < box.getMaxZ(); z++) {
          for (int y = box.getMin().getBlockY(); y < box.getMaxY(); y++) {
            var point = new Point(x, y, z);
            if (edits.containsKey(point)) {
              visitor.accept(entity, point);
              continue occupants;
            }
          }
        }
      }
    }
  }
}
