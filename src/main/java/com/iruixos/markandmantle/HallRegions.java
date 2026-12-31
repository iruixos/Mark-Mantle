package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.block.Block;

/**
 * Inclusive block bounds. Registration and event lookups run on the server thread without loading
 * chunks.
 */
final class HallRegions {
  private record ChunkKey(UUID world, int x, int z) {}

  private record Region(String hall, int x0, int y0, int z0, int x1, int y1, int z1) {
    boolean contains(int x, int y, int z) {
      return x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1;
    }
  }

  private final Map<ChunkKey, List<Region>> chunks = new HashMap<>();

  void add(Hall hall) {
    HallLayout layout = hall.layout();
    var extent = hall.extent();
    // Allow for the deepest permitted cut/fill foundation under the building.
    add(
        hall,
        new Point(extent.left(), Math.min(-12, extent.low()), extent.front()),
        new Point(extent.right(), extent.high(), extent.rear()));
    int width = layout == HallLayout.RED_MESA ? 3 : 2;
    add(hall, new Point(-width, -2, -2), new Point(width, 3, -1));
  }

  // The approach is protected from ambient spawns only. It does not claim building rights.
  static final int APPROACH = 8;

  void addApproach(Hall hall) {
    var e = hall.extent();
    add(
        hall,
        new Point(
            e.left() - APPROACH,
            Math.min(-12, e.low() - APPROACH),
            Math.min(-2, e.front()) - APPROACH),
        new Point(e.right() + APPROACH, e.high() + APPROACH, e.rear() + APPROACH));
  }

  private void add(Hall hall, Point first, Point last) {
    Point a = hall.at(first);
    Point b = hall.at(last);
    Region region =
        new Region(
            hall.id(),
            Math.min(a.x(), b.x()),
            a.y(),
            Math.min(a.z(), b.z()),
            Math.max(a.x(), b.x()),
            b.y(),
            Math.max(a.z(), b.z()));
    for (int x = region.x0 >> 4; x <= region.x1 >> 4; x++) {
      for (int z = region.z0 >> 4; z <= region.z1 >> 4; z++) {
        chunks
            .computeIfAbsent(new ChunkKey(hall.world(), x, z), ignored -> new ArrayList<>())
            .add(region);
      }
    }
  }

  void remove(Hall hall) {
    chunks.values().forEach(regions -> regions.removeIf(region -> region.hall.equals(hall.id())));
    chunks.values().removeIf(List::isEmpty);
  }

  boolean contains(Block block) {
    return contains(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
  }

  boolean contains(UUID world, int x, int y, int z) {
    for (Region region : chunks.getOrDefault(new ChunkKey(world, x >> 4, z >> 4), List.of())) {
      if (region.contains(x, y, z)) return true;
    }
    return false;
  }
}
