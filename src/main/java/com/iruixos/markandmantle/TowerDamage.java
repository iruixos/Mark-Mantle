package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/** Plans the missing masonry of one defeated S-rank tower without reading or editing the world. */
final class TowerDamage {
  private TowerDamage() {}

  private record Impact(double x, double y, double z, double radius) {
    double reach(int dx, int dy, int dz) {
      return radius - Math.sqrt(square(dx - x) + square(dy - y) + square(dz - z));
    }

    private static double square(double n) {
      return n * n;
    }
  }

  private record Candidate(Point point, double damage) {}

  static Set<Point> breaches(UUID hunt, Point base, Collection<Point> masonry) {
    // Local coordinates and a stable iteration order make retries independent of the map order.
    var random =
        new SplittableRandom(
            hunt.getMostSignificantBits() ^ Long.rotateLeft(hunt.getLeastSignificantBits(), 23));
    var impacts = new ArrayList<Impact>();
    int face = random.nextInt(4);
    for (double radius : new double[] {2.3, 1.9, 1.6, 1.2}) {
      double across = random.nextDouble(-3, 3);
      double height = random.nextDouble(1.3, 7);
      double side = face < 2 ? -3 : 3;
      impacts.add(
          face % 2 == 0
              ? new Impact(side, height, across, radius)
              : new Impact(across, height, side, radius));
      // Some blows overlap or wrap around a corner. Other walls can survive intact.
      face = (face + random.nextInt(1, 4)) % 4;
    }
    impacts.add(new Impact(random.nextDouble(-2, 2), 6, random.nextDouble(-2, 2), 1.4));

    // Grow the surviving masonry from the foundation, taking the least damaged neighbours
    // first. Every survivor has a path down to the ground, even at the battlements.
    var remaining = new HashSet<>(masonry);
    var unvisited = new HashMap<Point, Double>();
    var edge = new PriorityQueue<>(Comparator.comparingDouble(Candidate::damage));
    for (int x = -3; x <= 3; x++)
      for (int z = -3; z <= 3; z++)
        for (int y = 0; y <= 7; y++) {
          Point point = new Point(base.x() + x, base.y() + y, base.z() + z);
          // Keep the ladder backing and a connected roof beam to both hanging lanterns.
          boolean support =
              (x == 0 && z == -3 && y <= 6)
                  || (y == 6 && Math.abs(x) == 1 && z <= 0)
                  || (y == 6 && Math.abs(x) == 2 && z == 0);
          if (!remaining.contains(point)) {
            if (support) return Set.of();
            continue;
          }
          double reach = Double.NEGATIVE_INFINITY;
          for (Impact impact : impacts) reach = Math.max(reach, impact.reach(x, y, z));
          double damage = support ? Double.NEGATIVE_INFINITY : reach + random.nextDouble(-0.85, 0.85);
          if (y == 0) edge.add(new Candidate(point, damage));
          else unvisited.put(point, damage);
        }

    if (remaining.size() != edge.size() + unvisited.size()) return Set.of();
    int budget = remaining.size() / 4;
    while (remaining.size() > budget && !edge.isEmpty()) {
      Point p = edge.remove().point();
      remaining.remove(p);
      for (int offset : new int[] {-1, 1}) {
        visit(unvisited, edge, new Point(p.x() + offset, p.y(), p.z()));
        visit(unvisited, edge, new Point(p.x(), p.y() + offset, p.z()));
        visit(unvisited, edge, new Point(p.x(), p.y(), p.z() + offset));
      }
    }
    // Skip an incomplete or incompatible plan instead of cutting away a disconnected section.
    return remaining.size() == budget ? remaining : Set.of();
  }

  private static void visit(
      Map<Point, Double> unvisited, PriorityQueue<Candidate> edge, Point point) {
    Double damage = unvisited.remove(point);
    if (damage != null) edge.add(new Candidate(point, damage));
  }
}
