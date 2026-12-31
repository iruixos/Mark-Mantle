package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;

final class StonewatchInterior {
  static final List<HallFixture> FIXTURES = fixtures();

  private StonewatchInterior() {}

  // The stairs replace one of the posts. Its old marker cannot claim a new stair on removal.
  static List<HallFixture> fixtures(Hall hall) {
    return hall.needsExpansion()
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
