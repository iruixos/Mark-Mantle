package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TowerDamageTest {
  private static final Point BASE = new Point(-793, 84, 52);

  private static Point offset(int x, int y, int z) {
    return new Point(BASE.x() + x, BASE.y() + y, BASE.z() + z);
  }

  private static List<Point> masonry() {
    var stones = new ArrayList<Point>();
    for (int y = 0; y <= 7; y++) {
      for (int x = -3; x <= 3; x++) {
        for (int z = -3; z <= 3; z++) {
          boolean wall = Math.max(Math.abs(x), Math.abs(z)) == 3;
          if (!wall && (y != 6 || x == 0 && z == -2)) continue;
          if (x == 0 && z == 3 && y < 3) continue;
          if (y == 4 && (z == 0 || x == 0 && z == 3)) continue;
          if (y == 7 && (x + z) % 2 != 0) continue;
          stones.add(offset(x, y, z));
        }
      }
    }
    return stones;
  }

  @Test
  void sharedGeometryYieldsDifferentBreachesWithIntactSupports() {
    var original = masonry();
    assertEquals(198, original.size());
    var layouts = new HashSet<Set<Point>>();
    var random = new Random(113);
    for (int i = 0; i < 128; i++) {
      var id = new UUID(random.nextLong(), random.nextLong());
      Set<Point> breaches = TowerDamage.breaches(id, BASE, original);
      assertEquals(original.size() / 4, breaches.size());
      assertTrue(original.containsAll(breaches));
      assertTrue(layouts.add(breaches));
      for (int y = 0; y <= 6; y++) assertFalse(breaches.contains(offset(0, y, -3)));
      for (int x : new int[] {-2, 2}) assertFalse(breaches.contains(offset(x, 6, 0)));

      // Every fourth block on a diagonal would have no adjacent holes.
      long clustered =
          breaches.stream().filter(p -> neighbours(p).stream().anyMatch(breaches::contains)).count();
      assertTrue(clustered > breaches.size() / 2);
      Collections.shuffle(original, random);
      assertEquals(breaches, TowerDamage.breaches(id, BASE, original));

      var unsupported = new HashSet<>(original);
      unsupported.removeAll(breaches);
      var reached = new HashSet<Point>();
      int before;
      do {
        before = unsupported.size();
        for (Point p : unsupported)
          if (p.y() == BASE.y() || neighbours(p).stream().anyMatch(reached::contains)) reached.add(p);
        unsupported.removeAll(reached);
      } while (unsupported.size() < before);
      assertTrue(unsupported.isEmpty(), "floating masonry " + unsupported);
    }
  }

  private static List<Point> neighbours(Point p) {
    return List.of(
        new Point(p.x() - 1, p.y(), p.z()),
        new Point(p.x() + 1, p.y(), p.z()),
        new Point(p.x(), p.y() - 1, p.z()),
        new Point(p.x(), p.y() + 1, p.z()),
        new Point(p.x(), p.y(), p.z() - 1),
        new Point(p.x(), p.y(), p.z() + 1));
  }

  @Test
  void missingSupportOrForeignMasonrySkipsTheEffect() {
    var stones = masonry();
    stones.add(offset(5, 0, 0));
    assertTrue(TowerDamage.breaches(UUID.randomUUID(), BASE, stones).isEmpty());
    stones.removeLast();
    stones.remove(offset(0, 3, -3));
    assertTrue(TowerDamage.breaches(UUID.randomUUID(), BASE, stones).isEmpty());
  }
}
