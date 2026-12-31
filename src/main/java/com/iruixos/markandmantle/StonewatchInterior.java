package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallBuilder.PlanBuilder;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Rotatable;

final class StonewatchInterior {
  static final List<HallFixture> FIXTURES = fixtures();

  private StonewatchInterior() {}

  static Point originalLectern(Rank rank) {
    return switch (rank) {
      case D -> new Point(-8, 1, 5);
      case C -> new Point(-8, 1, 9);
      case B -> new Point(-8, 1, 13);
      case A -> new Point(8, 1, 13);
      case S -> new Point(8, 1, 7);
    };
  }

  // One block from the lectern towards the counter, in hall-local coordinates.
  static Point counterOffset(Rank rank) {
    return switch (rank) {
      case D, C -> new Point(1, 0, 0);
      case B -> new Point(-1, 0, 0);
      case A -> new Point(0, 0, -1); // Front window, facing the gallery and the loft stairs.
      case S -> new Point(0, 0, 1);
    };
  }

  // The new counters have their own sign posts. Upstairs even the standards
  // stand on the desks, independent of the windows and sloping roof.
  static void stations(PlanBuilder b, Hall hall) {
    // Clear the L-shaped shelves and their lamps beside the first landing.
    for (int u = -9; u <= -7; u++) for (int y = 6; y <= 7; y++) b.put(u, y, 15, Material.AIR);
    b.put(-8, 8, 15, Material.AIR);
    b.put(-9, 8, 13, Material.AIR);
    for (int v : new int[] {12, 15}) {
      b.put(-9, 6, v, Material.DARK_OAK_PLANKS);
      b.lantern(-9, 7, v, false);
    }

    // Keep the barrel, lamp and carpet free at the turn from the loft stairs.
    for (Rank rank : Rank.values()) {
      Point desk = hall.localLectern(rank);
      Point offset = counterOffset(rank);
      int side = offset.x();
      int back = offset.z();
      int u = desk.x() + side;
      int v = desk.z() + back;
      int y = desk.y();
      BlockFace front = hall.rankSignFacing(rank);
      b.directional(desk.x(), y, desk.z(), Material.LECTERN, -side, -back);
      counter(b, u, y, v, Material.DARK_OAK_SIGN, front);
      if (rank == Rank.S) {
        // The centre of the three map tables faces the approach from the loft rail.
        b.put(desk.x(), y + 1, desk.z(), Material.AIR);
        for (int du : new int[] {-1, 1}) counter(b, u + du, y, v, Material.RED_BANNER, front);
      } else if (rank == Rank.D || rank == Rank.C) {
        // Retain the two original stone surrounds and the existing banner mounts.
        boolean nearest = rank == Rank.D;
        var trim = nearest ? Material.CHISELED_STONE_BRICKS : Material.STONE_BRICKS;
        for (int h = y; h <= y + 3; h++) {
          b.put(u, h, v - 1, trim);
          b.put(u, h, v + 1, trim);
        }
        b.directional(
            u,
            y + 3,
            v,
            nearest ? Material.WHITE_WALL_BANNER : Material.GREEN_WALL_BANNER,
            -side,
            0);
      } else {
        if (rank == Rank.B) counter(b, u, y, v + 1, Material.BLUE_BANNER, front);
        else counter(b, u + 1, y, v, Material.YELLOW_BANNER, front);
      }
    }
  }

  private static void counter(PlanBuilder b, int u, int y, int v, Material item, BlockFace front) {
    b.put(u, y, v, Material.DARK_OAK_PLANKS);
    var display = (Rotatable) Bukkit.createBlockData(item);
    display.setRotation(front);
    b.put(u, y + 1, v, display);
  }

  // The stairs replace one of the posts. Its old marker cannot claim a new stair on removal.
  static List<HallFixture> fixtures(Hall hall) {
    return !hall.hasExpansion()
        ? FIXTURES
        : FIXTURES.stream()
            .filter(f -> !HallExpansion.of(hall.layout()).cells.containsKey(f.position()))
            .toList();
  }

  private static List<HallFixture> fixtures() {
    List<HallFixture> fixtures = new ArrayList<>();
    // The old posts end at y=8. At these six points the roof underside is y=10.
    for (int v : new int[] {5, 10, 15}) {
      for (int u : new int[] {-4, 4}) {
        fixtures.add(
            new HallFixture(
                new Point(u, 9, v),
                Material.STRIPPED_DARK_OAK_LOG,
                BlockFace.UP,
                Material.DEEPSLATE_TILES));
      }
    }

    // A woven entry runner and a separate reception rug leave the centre table accessible.
    for (int v : new int[] {2, 3, 4, 5, 12, 13, 14}) {
      for (int u = -1; u <= 1; u++) {
        Material colour = u == 0 ? Material.GREEN_CARPET : Material.GRAY_CARPET;
        if (u == 0 && (v == 3 || v == 13)) {
          colour = Material.YELLOW_CARPET;
        }
        fixtures.add(floor(u, v, colour));
      }
    }

    // Reception standards stand on matching archive cabinets against the rear wall.
    for (int u : new int[] {-4, 4}) {
      fixtures.add(floor(u, 16, Material.BOOKSHELF));
      fixtures.add(on(u, 2, 16, Material.BOOKSHELF, Material.BOOKSHELF));
      fixtures.add(
          new HallFixture(
              new Point(u, 3, 16),
              Material.GREEN_BANNER,
              BlockFace.DOWN,
              Material.BOOKSHELF,
              List.of(),
              true));
    }
    fixtures.add(on(-9, 3, 16, Material.POTTED_FERN, Material.BOOKSHELF));
    fixtures.add(on(-7, 3, 16, Material.LANTERN, Material.BOOKSHELF));
    for (int u : new int[] {-5, -4, 4, 5}) {
      fixtures.add(floor(u, 12, Material.SPRUCE_STAIRS));
    }

    // Outfitters' workbench beside the supply barrels, and a cabinet for the map table.
    fixtures.add(floor(5, 3, Material.SMITHING_TABLE));
    fixtures.add(floor(6, 3, Material.ANVIL));
    fixtures.add(on(9, 2, 3, Material.LANTERN, Material.SPRUCE_PLANKS));
    fixtures.add(floor(3, 6, Material.BOOKSHELF));
    fixtures.add(on(3, 2, 6, Material.POTTED_SPRUCE_SAPLING, Material.BOOKSHELF));
    return List.copyOf(fixtures);
  }

  private static HallFixture floor(int u, int v, Material material) {
    return on(u, 1, v, material, Material.SPRUCE_PLANKS);
  }

  private static HallFixture on(int u, int y, int v, Material material, Material support) {
    return new HallFixture(new Point(u, y, v), material, BlockFace.DOWN, support);
  }

  static NamespacedKey marker(Hall hall, Point local) {
    return MarkAndMantle.guildKey(
        "stonewatch_interior/" + hall.id() + "/" + local.x() + "_" + local.y() + "_" + local.z());
  }
}
