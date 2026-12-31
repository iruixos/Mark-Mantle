package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.Lectern;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.sign.Side;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

final class HallBuilder {
  private static final Set<Material> NATURAL_GROUND =
      Set.of(
          Material.GRASS_BLOCK,
          Material.DIRT,
          Material.COARSE_DIRT,
          Material.ROOTED_DIRT,
          Material.PODZOL,
          Material.MYCELIUM,
          Material.STONE,
          Material.ANDESITE,
          Material.DIORITE,
          Material.GRANITE,
          Material.GRAVEL,
          Material.SAND,
          Material.RED_SAND,
          Material.SANDSTONE,
          Material.RED_SANDSTONE,
          Material.SNOW_BLOCK,
          Material.SNOW,
          Material.CLAY,
          Material.MUD,
          Material.TERRACOTTA,
          Material.WHITE_TERRACOTTA,
          Material.ORANGE_TERRACOTTA,
          Material.YELLOW_TERRACOTTA,
          Material.BROWN_TERRACOTTA,
          Material.RED_TERRACOTTA,
          Material.LIGHT_GRAY_TERRACOTTA,
          Material.MOSS_BLOCK,
          Material.DEEPSLATE,
          Material.DRIPSTONE_BLOCK);
  private static final Set<Material> EXCAVATION =
      Set.of(
          Material.ICE,
          Material.PACKED_ICE,
          Material.BLUE_ICE,
          Material.TUFF,
          Material.DEEPSLATE_COAL_ORE,
          Material.DEEPSLATE_COPPER_ORE,
          Material.DEEPSLATE_IRON_ORE,
          Material.DEEPSLATE_GOLD_ORE,
          Material.DEEPSLATE_REDSTONE_ORE,
          Material.DEEPSLATE_LAPIS_ORE,
          Material.DEEPSLATE_EMERALD_ORE,
          Material.DEEPSLATE_DIAMOND_ORE,
          Material.COAL_ORE,
          Material.COPPER_ORE,
          Material.IRON_ORE,
          Material.GOLD_ORE,
          Material.REDSTONE_ORE,
          Material.LAPIS_ORE,
          Material.EMERALD_ORE,
          Material.DIAMOND_ORE);

  enum Facing {
    SOUTH(0, 1),
    WEST(-1, 0),
    NORTH(0, -1),
    EAST(1, 0);

    private final int fx;
    private final int fz;

    Facing(int fx, int fz) {
      this.fx = fx;
      this.fz = fz;
    }

    float yaw() {
      return switch (this) {
        case SOUTH -> 0;
        case WEST -> 90;
        case NORTH -> 180;
        case EAST -> -90;
      };
    }

    Point point(int x, int y, int z, int across, int up, int in) {
      return new Point(x + across * fz - in * fx, y + up, z - across * fx - in * fz);
    }

    BlockFace direction(int across, int in) {
      Point offset = point(0, 0, 0, across, 0, in);
      for (BlockFace face :
          List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST)) {
        if (face.getModX() == offset.x() && face.getModZ() == offset.z()) {
          return face;
        }
      }
      throw new IllegalArgumentException("Expected a cardinal direction");
    }
  }

  record Site(
      String id,
      String name,
      String profile,
      World world,
      int x,
      int z,
      Facing facing,
      Integer floorOverride,
      HallLayout layout) {
    Point point(int across, int y, int in) {
      return facing.point(x, y, z, across, 0, in);
    }
  }

  record GradeMarker(Point point, boolean fill) {}

  record Plan(
      Hall hall,
      Map<Point, BlockData> edits,
      Map<Point, String> before,
      int cut,
      int fill,
      List<Point> edges,
      List<GradeMarker> grading) {}

  private record Surface(int across, int in, int y) {}

  static Plan plan(Site site, int limit) {
    try {
      return plan(site, limit, HallWork.INLINE, () -> {});
    } catch (java.io.IOException failure) {
      throw new java.io.UncheckedIOException(failure);
    }
  }

  static Plan plan(Site site, int limit, HallWork work, HallWork.Action guard)
      throws java.io.IOException {
    World world = site.world();
    HallLayout layout = site.layout();
    var extent = layout.extent();
    List<Surface> surfaces = new ArrayList<>();
    Map<Integer, Integer> counts = new HashMap<>();
    List<Point> columns = new ArrayList<>();
    for (int u = -layout.halfWidth; u <= layout.halfWidth; u++) {
      for (int v = 0; v <= layout.back; v++) {
        if (layout != HallLayout.FROSTLINE || layout.foundation(u, v) || layout.landing(u, v))
          columns.add(new Point(u, 0, v));
      }
    }
    work.each(
        columns,
        guard,
        column -> {
          Point horizontal = site.point(column.x(), 0, column.z());
          int y = surface(world, horizontal.x(), horizontal.z());
          surfaces.add(new Surface(column.x(), column.z(), y));
          counts.merge(y, 1, Integer::sum);
        });
    List<Integer> heights = surfaces.stream().map(Surface::y).sorted().toList();
    int median = heights.get(heights.size() / 2);
    int common =
        counts.keySet().stream()
            .min(
                Comparator.<Integer>comparingInt(y -> -counts.get(y))
                    .thenComparingInt(y -> Math.abs(y - median))
                    .thenComparingInt(Integer::intValue))
            .orElseThrow();
    int floor = site.floorOverride() == null ? common + 1 : site.floorOverride();
    Hall hall =
        work.main(
            () -> {
              if ((long) floor + Math.min(-1, extent.low()) < world.getMinHeight()
                  || (long) floor + extent.high() >= world.getMaxHeight())
                throw new IllegalArgumentException(
                    "The hall would exceed the world's building height.");
              return new Hall(
                  site.id(),
                  site.name(),
                  site.profile(),
                  world.getUID(),
                  site.x(),
                  floor,
                  site.z(),
                  site.facing(),
                  layout);
            });
    PlanBuilder builder = new PlanBuilder(hall);
    int[] cut = {0}, fill = {0};
    List<GradeMarker> grading = new ArrayList<>();
    work.each(
        surfaces,
        guard,
        surface -> {
          int u = surface.across();
          int v = surface.in();
          int y = surface.y();
          int ground = floor - 1;
          Point at = site.point(u, y, v);
          int difference = ground - y;
          if (Math.abs(difference) > limit) {
            throw new IllegalArgumentException(
                "Cut or fill exceeds " + limit + " blocks near " + coordinates(at) + ".");
          }
          boolean landing = layout.landing(u, v);
          boolean foundation = layout.foundation(u, v);
          if (landing && Math.abs(difference) > 1) {
            throw new IllegalArgumentException(
                "The front steps would miss the ground near " + coordinates(at) + ".");
          }
          cut[0] = Math.max(cut[0], Math.max(0, -difference));
          fill[0] = Math.max(fill[0], foundation || landing ? Math.max(0, difference) : 0);
          if ((u & 1) == 0
              && (v & 1) == 0
              && (difference < 0 || difference > 0 && (foundation || landing))) {
            grading.add(new GradeMarker(site.point(u, Math.max(y, ground) + 1, v), difference > 0));
          }
          for (int clear = Math.min(floor, y + 1); clear < floor + layout.top; clear++) {
            builder.put(u, clear - floor, v, Material.AIR);
          }
          if (foundation || landing) {
            for (int base = y + 1; base <= ground; base++) {
              Material stone =
                  layout == HallLayout.RED_MESA
                      ? Material.RED_SANDSTONE
                      : switch (Math.floorMod(u * 19 + v * 13 + base, 7)) {
                        case 0 -> Material.ANDESITE;
                        case 1, 2 -> Material.COBBLESTONE;
                        default -> base == ground ? Material.STONE_BRICKS : Material.COBBLESTONE;
                      };
              builder.put(u, base - floor, v, stone);
            }
          }
        });
    work.step(
        () -> {
          buildLayout(builder, hall);
          layout.style.fixtures.forEach(builder::fixture);
          lightNewRoof(builder, layout);
          builder.expand();
        });
    Map<Point, BlockData> edits = new LinkedHashMap<>();
    Map<Point, String> before = new LinkedHashMap<>();
    work.each(
        builder.blocks.entrySet(),
        guard,
        entry -> {
          Point point = entry.getKey();
          Block block = block(world, point);
          BlockData desired = entry.getValue();
          BlockData actual = block.getBlockData();
          String obstacle = obstruction(hall, point, actual, desired);
          if (obstacle != null)
            throw new IllegalArgumentException(
                "Kept "
                    + actual.getMaterial()
                    + " at "
                    + coordinates(point)
                    + " ("
                    + obstacle
                    + ").");
          Material material = actual.getMaterial();
          if (!actual.equals(desired) && !(material.isAir() && desired.getMaterial().isAir())) {
            edits.put(point, desired);
            before.put(point, actual.getAsString());
          }
        });
    List<Point> edges = new ArrayList<>();
    for (int u = extent.left(); u <= extent.right(); u++) {
      edges.add(site.point(u, floor + 1, extent.front()));
      edges.add(site.point(u, floor + 1, extent.rear()));
    }
    for (int v = extent.front() + 1; v < extent.rear(); v++) {
      edges.add(site.point(extent.left(), floor + 1, v));
      edges.add(site.point(extent.right(), floor + 1, v));
    }
    return new Plan(hall, edits, before, cut[0], fill[0], List.copyOf(edges), List.copyOf(grading));
  }

  // Use the same terrain rules for new halls and their extensions. Only solid quay and pile
  // blocks may displace open water. The area between the moorings is never drained.
  static String obstruction(Hall hall, Point point, BlockData actual, BlockData desired) {
    Material material = actual.getMaterial();
    if (actual instanceof org.bukkit.block.data.type.Leaves leaves && leaves.isPersistent()) {
      return "persistent leaves";
    }
    if (material == Material.WATER
        && hall.layout() == HallLayout.TIDEGLASS
        && point.y() <= hall.floor()
        && desired.getMaterial().isSolid()) return null;
    if (material == Material.WATER
        || material == Material.LAVA
        || actual instanceof org.bukkit.block.data.Waterlogged w && w.isWaterlogged()) {
      return material == Material.LAVA || material == Material.WATER
          ? "liquid"
          : "waterlogged block";
    }
    if (!material.isAir()
        && !vegetation(material)
        && !NATURAL_GROUND.contains(material)
        && !((hall.layout() == HallLayout.FROSTLINE || hall.layout().structureVersion() > 1)
            && EXCAVATION.contains(material))) {
      return "outside the allowed terrain list";
    }
    return null;
  }

  /** The historic template is still needed for halls with no original terrain record. */
  static Map<Point, BlockData> blueprint(Hall hall) {
    PlanBuilder builder = new PlanBuilder(hall);
    buildLayout(builder, hall);
    // The library shelves and map desk are part of the expanded floor plan.
    if (hall.layout() == HallLayout.STONEWATCH && hall.hasExpansion()) builder.expand();
    return builder.blocks;
  }

  static Map<Point, BlockData> originalPlan(Hall hall) {
    PlanBuilder builder = new PlanBuilder(hall);
    buildLayout(builder, hall);
    hall.layout().style.fixtures.forEach(builder::fixture);
    lightNewRoof(builder, hall.layout());
    return builder.blocks;
  }

  private static void buildLayout(PlanBuilder builder, Hall hall) {
    switch (hall.layout()) {
      case TIDEGLASS -> TideglassHall.build(builder);
      case SUNSPIRE -> SunspireHall.build(builder);
      case WILLOWMERE -> WillowmereHall.build(builder);
      case RED_MESA -> RedMesaLodge.build(builder, hall.facing());
      case STONEWATCH -> {
        builder.buildStonewatch();
        StonewatchInterior.FIXTURES.forEach(builder::fixture);
      }
      case FROSTLINE -> FrostlineHall.build(builder, hall.facing(), hall.legacyFrostlineBoards());
    }
    // In Stonewatch the upper stations must be drawn on top of the expansion.
    if (!hall.stonewatchBoards()) for (Rank rank : Rank.values()) builder.station(rank);
  }

  private static void lightNewRoof(PlanBuilder b, HallLayout layout) {
    switch (layout) {
      case STONEWATCH -> {
        b.lanternPairs(4, 11, 3, 9, 15);
        b.lanternPairs(8, 9, 3, 9, 15);
      }
      case RED_MESA -> b.lanternPairs(3, 6, 1); // Front portico outside the parapet.
      case FROSTLINE -> b.lanternPairs(2, 19, 8); // Either side of the ice finial.
      case TIDEGLASS -> {
        b.lanternPairs(2, 14, 4, 11);
        b.lanternPairs(4, 13, 8);
        b.lanternPairs(8, 7, 6, 13);
        b.lantern(0, 8, 1, false);
        b.lantern(0, 7, 15, false);
      }
      case SUNSPIRE -> {
        b.lanternPairs(11, 8, 6, 12, 18);
        b.lanternPairs(5, 5, 8, 15);
        b.lanternPairs(3, 9, 20);
        b.lantern(0, 7, 16, false);
      }
      case WILLOWMERE -> {
        b.lanternPairs(3, 7, 2);
        b.lanternPairs(8, 6, 8, 13);
        // Three full copper blocks give the ridge lanterns level feet on the sloped roof.
        for (int u : new int[] {-7, 0, 7}) {
          int v = u == 0 ? 21 : 18;
          b.put(u, 13, v, Material.WAXED_WEATHERED_CUT_COPPER);
          b.lantern(u, 14, v, false);
        }
      }
    }
  }

  private static int surface(World world, int x, int z) {
    int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
    while (y > world.getMinHeight() && vegetation(world.getBlockAt(x, y, z).getType())) {
      y--;
    }
    Block ground = world.getBlockAt(x, y, z);
    if (!ground.getType().isSolid() || ground.isLiquid()) {
      throw new IllegalArgumentException(
          "Expected dry, solid ground near " + x + ", " + y + ", " + z + ".");
    }
    return y;
  }

  private static boolean vegetation(Material material) {
    return Tag.LEAVES.isTagged(material)
        || Tag.SAPLINGS.isTagged(material)
        || Tag.FLOWERS.isTagged(material)
        || material == Material.SHORT_GRASS
        || material == Material.TALL_GRASS
        || material == Material.FERN
        || material == Material.LARGE_FERN
        || material == Material.SNOW
        || material == Material.DEAD_BUSH;
  }

  static Block block(World world, Point p) {
    return world.getBlockAt(p.x(), p.y(), p.z());
  }

  static double standingHeight(World world, Point point) {
    var feet = block(world, point);
    var head = feet.getRelative(BlockFace.UP);
    if (!head.isPassable()
        || feet.isLiquid()
        || head.isLiquid()
        || !feet.getRelative(BlockFace.DOWN)
            .getBlockData()
            .isFaceSturdy(BlockFace.UP, BlockSupport.CENTER)) return Double.NaN;
    if (feet.isPassable()) return point.y();
    if ((Tag.WOOL_CARPETS.isTagged(feet.getType()) || feet.getType() == Material.MOSS_CARPET)
        && head.getRelative(BlockFace.UP).isPassable()) return point.y() + 1.0 / 16;
    return Double.NaN;
  }

  private static String coordinates(Point point) {
    return point.x() + ", " + point.y() + ", " + point.z();
  }

  static Map<Point, List<String>> signLabels(Hall hall) {
    Map<Point, List<String>> labels = new LinkedHashMap<>();
    labels.put(hall.at(hall.layout().entranceSign), List.of("⚔", hall.name(), "Bounty Guild"));
    labels.put(hall.at(hall.layout().receptionSign), List.of("", "Reception", ""));
    if (hall.layout() == HallLayout.RED_MESA) {
      RedMesaLodge.labelRooms(labels, hall);
    } else if (hall.layout() == HallLayout.FROSTLINE) {
      FrostlineHall.labelRooms(labels, hall);
    }
    for (Rank rank : Rank.values()) {
      labels.put(hall.rankSign(rank), List.of("", rank + "-Rank", "Bounties"));
    }
    HallExpansion.labels(labels, hall);
    return labels;
  }

  static void place(World world, Plan plan, HallWork work, HallWork.Action guard)
      throws java.io.IOException {
    HallStyle style = plan.hall().layout().style;
    var standards = work.main(() -> style.standards(plan.hall()));
    work.each(
        plan.edits().entrySet(),
        guard,
        edit -> {
          Block block = block(world, edit.getKey());
          if (!block.getBlockData().getAsString().equals(plan.before().get(edit.getKey()))) {
            throw new IllegalStateException("Terrain changed at " + edit.getKey());
          }
          if (standards.contains(edit.getKey())) style.placeCrest(block, edit.getValue());
          else block.setBlockData(edit.getValue(), false);
          if (!block.getBlockData().equals(edit.getValue())) {
            throw new IllegalStateException("Could not place hall block at " + edit.getKey());
          }
        });
    work.each(
        List.of(Rank.values()),
        guard,
        rank -> {
          Point point = plan.hall().lectern(rank);
          requireUnchangedTile(world, plan, point);
          stockBoard(world, plan.hall(), rank);
        });
    var labels = signLabels(plan.hall());
    work.each(
        labels.entrySet(),
        guard,
        entry -> {
          requireUnchangedTile(world, plan, entry.getKey());
          sign(world, entry.getKey(), entry.getValue().toArray(String[]::new));
        });
  }

  private static void requireUnchangedTile(World world, Plan plan, Point point) {
    var desired = plan.edits().get(point);
    var state = block(world, point).getState();
    if (desired == null
        || !desired.equals(state.getBlockData())
        || state instanceof Lectern board && !board.getSnapshotInventory().isEmpty()
        || !java.util.Objects.equals(
            HallMetadata.fingerprint(desired.createBlockState()), HallMetadata.fingerprint(state)))
      throw new IllegalStateException("Hall fixture was changed during construction at " + point);
  }

  /**
   * Resolve Paper’s lazy entity, block-state and text serializers during startup, before players
   * join.
   */
  static void warmRuntime(World world) {
    world.createEntity(
        new org.bukkit.Location(world, 0, world.getMinHeight() + 1, 0),
        org.bukkit.entity.Villager.class);
    HallMetadata.fingerprint(Material.SPRUCE_WALL_SIGN.createBlockData().createBlockState());
    HallMetadata.fingerprint(Material.LECTERN.createBlockData().createBlockState());
    vegetation(Material.GRASS_BLOCK);
  }

  static ItemStack boardBook(Hall hall, Rank rank) {
    ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
    BookMeta meta = (BookMeta) book.getItemMeta();
    meta.setTitle(rank + "-Rank Bounties");
    meta.setAuthor(hall.name());
    meta.addPages(Component.text("Read this lectern to view the current bounty."));
    book.setItemMeta(meta);
    return book;
  }

  static void stockBoard(World world, Hall hall, Rank rank) {
    Lectern lectern = (Lectern) block(world, hall.lectern(rank)).getState();
    lectern.getSnapshotInventory().setItem(0, boardBook(hall, rank));
    var lecternData = (org.bukkit.block.data.type.Lectern) lectern.getBlockData();
    lecternData.setHasBook(true);
    lectern.setBlockData(lecternData);
    if (!lectern.update(true, false)) {
      throw new IllegalStateException("Could not stock the " + rank + " lectern");
    }
  }

  static void lowerRankSign(
      World world,
      Hall hall,
      Rank rank,
      java.util.function.Predicate<org.bukkit.util.BoundingBox> allowed) {
    Point position = hall.rankSign(rank);
    BlockFace facing = hall.rankSignFacing(rank);
    int supportX = position.x() - facing.getModX();
    int supportZ = position.z() - facing.getModZ();
    if (!world.isChunkLoaded(position.x() >> 4, position.z() >> 4)
        || !world.isChunkLoaded(supportX >> 4, supportZ >> 4)) {
      return;
    }

    Block destination = block(world, position);
    Block old = destination.getRelative(BlockFace.UP);
    if (!destination.getType().isAir()
        || old.getType() != Material.SPRUCE_WALL_SIGN
        || !(old.getState() instanceof Sign existing)) return;

    Directional shape = (Directional) existing.getBlockData();
    var lines = List.of("", rank + "-Rank", "Bounties");
    if (shape.getFacing() != facing
        || !shape.isSupported(destination)
        || !HallMetadata.generatedSign(existing, lines)) return;

    if (!allowed.test(
        new org.bukkit.util.BoundingBox(
            position.x(),
            position.y(),
            position.z(),
            position.x() + 1,
            position.y() + 2,
            position.z() + 1))) return;

    // Protection providers can run callbacks. Only move a complete stock sign into unchanged air.
    if (!destination.getType().isAir()
        || !shape.isSupported(destination)
        || !(old.getState() instanceof Sign source)
        || !shape.equals(source.getBlockData())
        || !HallMetadata.generatedSign(source, lines)) return;
    BlockState previous = destination.getState();
    destination.setBlockData(shape, false);
    Sign moved = (Sign) destination.getState();
    label(moved, lines);
    if (moved.update(false, false)
        && destination.getState() instanceof Sign installed
        && HallMetadata.generatedSign(installed, lines)) {
      old.setType(Material.AIR, false);
    } else if (shape.equals(destination.getBlockData())) {
      previous.update(true, false);
    }
  }

  static void sign(World world, Point point, String... lines) {
    Sign sign = (Sign) block(world, point).getState();
    label(sign, List.of(lines));
    if (!sign.update(true, false))
      throw new IllegalStateException("Could not label sign at " + point);
  }

  static void label(Sign sign, List<String> lines) {
    for (int row = 0; row < lines.size(); row++) {
      sign.getSide(Side.FRONT).line(row, Component.text(lines.get(row)));
    }
    // The standing dark oak rank signs in Stonewatch sit in shadow between
    // the pillars. Use the same high contrast on the upper floors at night.
    if (sign.getType() == Material.DARK_OAK_SIGN
        && lines.size() == 3
        && lines.get(2).equals("Bounties")) {
      var front = sign.getSide(Side.FRONT);
      front.setColor(org.bukkit.DyeColor.WHITE);
      front.setGlowingText(true);
    }
    sign.setWaxed(true);
  }

  static final class PlanBuilder {
    private final Hall hall;
    private final Map<Point, BlockData> blocks = new LinkedHashMap<>();
    private final Map<Material, BlockData> blockTypes = new java.util.EnumMap<>(Material.class);

    PlanBuilder(Hall hall) {
      this.hall = hall;
    }

    void fixture(HallFixture fixture) {
      Point p = fixture.position();
      put(p.x(), p.y(), p.z(), fixture.blockData(hall.facing()));
    }

    void put(int u, int y, int v, Material material) {
      put(u, y, v, blockTypes.computeIfAbsent(material, Bukkit::createBlockData));
    }

    void put(int u, int y, int v, BlockData data) {
      blocks.put(hall.facing().point(hall.x(), hall.floor(), hall.z(), u, y, v), data);
    }

    void directional(int u, int y, int v, Material material, int across, int inward) {
      Directional data = (Directional) Bukkit.createBlockData(material);
      data.setFacing(hall.facing().direction(across, inward));
      put(u, y, v, data);
    }

    void lantern(int u, int y, int v, boolean hanging) {
      Lantern data = (Lantern) Bukkit.createBlockData(Material.LANTERN);
      data.setHanging(hanging);
      put(u, y, v, data);
    }

    private void lanternPairs(int across, int y, int... rows) {
      for (int v : rows) {
        lantern(-across, y, v, false);
        lantern(across, y, v, false);
      }
    }

    void door(int u, int y, int v, Material material, int across, int inward, Door.Hinge hinge) {
      for (Bisected.Half half : Bisected.Half.values()) {
        Door door = (Door) Bukkit.createBlockData(material);
        door.setFacing(hall.facing().direction(across, inward));
        door.setHinge(hinge);
        door.setHalf(half);
        put(u, half == Bisected.Half.TOP ? y + 1 : y, v, door);
      }
    }

    void bed(int u, int foot, Material material) {
      bed(u, 1, foot, material);
    }

    void bed(int u, int y, int foot, Material material) {
      for (Bed.Part part : Bed.Part.values()) {
        Bed bed = (Bed) Bukkit.createBlockData(material);
        bed.setFacing(hall.facing().direction(0, 1));
        bed.setPart(part);
        put(u, y, part == Bed.Part.HEAD ? foot + 1 : foot, bed);
      }
    }

    void buildStonewatch() {
      for (int u = -10; u <= 10; u++) {
        for (int v = 1; v <= 17; v++) {
          boolean wall = Math.abs(u) == 10 || v == 1 || v == 17;
          put(u, 0, v, wall ? Material.STONE_BRICKS : Material.SPRUCE_PLANKS);
          if (!wall) {
            continue;
          }
          boolean post = Math.abs(u) == 10 && (v - 1) % 4 == 0 || (v == 1 || v == 17) && u % 5 == 0;
          for (int y = 1; y <= 6; y++) {
            boolean window =
                v == 1 && (Math.abs(u) == 4 || Math.abs(u) == 6)
                    || Math.abs(u) == 10 && (v == 3 || v == 11 || v == 15);
            Material wallMaterial =
                post || y == 6
                    ? Material.STRIPPED_DARK_OAK_LOG
                    : y <= 2 ? Material.STONE_BRICKS : Material.CALCITE;
            put(u, y, v, !post && window && y >= 2 && y <= 4 ? Material.GLASS : wallMaterial);
          }
        }
      }
      for (int u = -11; u <= 11; u++) {
        int rise = (11 - Math.abs(u)) / 2;
        for (int v = 0; v <= 18; v++) {
          if (u == 0) {
            put(u, 8 + rise, v, Material.DEEPSLATE_TILE_SLAB);
          } else if (Math.abs(u) % 2 == 0) {
            put(u, 7 + rise, v, Material.DEEPSLATE_TILES);
          } else {
            directional(u, 7 + rise, v, Material.DEEPSLATE_TILE_STAIRS, -Integer.signum(u), 0);
          }
          if ((v == 1 || v == 17) && Math.abs(u) <= 10) {
            for (int y = 7; y < 7 + rise + (u == 0 ? 1 : 0); y++) {
              put(u, y, v, u % 5 == 0 ? Material.STRIPPED_DARK_OAK_LOG : Material.CALCITE);
            }
          }
        }
      }
      // The ridge cap at y=13 is above the y=12 clearing envelope.
      for (int u = -2; u <= 2; u++) {
        directional(u, 0, 0, Material.STONE_BRICK_STAIRS, 0, 1);
        put(u, 5, 0, Material.SPRUCE_SLAB);
      }
      for (int u : new int[] {-1, 0}) {
        door(u, 1, 1, Material.SPRUCE_DOOR, 0, -1, u == -1 ? Door.Hinge.LEFT : Door.Hinge.RIGHT);
      }
      put(0, 4, 1, Material.CALCITE);
      directional(0, 4, 0, Material.SPRUCE_WALL_SIGN, 0, -1);
      lantern(-2, 4, 0, true);
      lantern(2, 4, 0, true);
      // Interior furniture and the counter.
      for (int u = -2; u <= 2; u++) {
        put(u, 1, 15, Material.DARK_OAK_PLANKS);
      }
      put(-2, 2, 15, Material.BELL);
      lantern(2, 2, 15, false);
      directional(0, 3, 16, Material.SPRUCE_WALL_SIGN, 0, -1);
      for (int u = -1; u <= 1; u++) {
        for (int v = 8; v <= 10; v++) {
          put(u, 1, v, Material.SPRUCE_PLANKS);
          TrapDoor surface = (TrapDoor) Bukkit.createBlockData(Material.SPRUCE_TRAPDOOR);
          surface.setHalf(Bisected.Half.TOP);
          put(u, 2, v, surface);
        }
      }
      org.bukkit.block.data.Lightable candle =
          (org.bukkit.block.data.Lightable) Bukkit.createBlockData(Material.CANDLE);
      candle.setLit(true);
      put(0, 3, 9, candle);
      put(0, 1, 7, Material.SPRUCE_SLAB);
      put(0, 1, 11, Material.SPRUCE_SLAB);
      put(2, 1, 6, Material.CARTOGRAPHY_TABLE);
      for (int u : new int[] {-9, -8, -7, 7, 8, 9}) {
        put(u, 1, 16, u < 0 ? Material.BOOKSHELF : Material.DARK_OAK_PLANKS);
        put(u, 2, 16, u < 0 ? Material.BOOKSHELF : Material.COBBLESTONE_WALL);
      }
      put(8, 3, 16, Material.SKELETON_SKULL);
      put(7, 1, 3, Material.BARREL);
      put(8, 1, 3, Material.BARREL);
      put(9, 1, 3, Material.SPRUCE_PLANKS);
      put(-8, 1, 2, Material.CAMPFIRE);
      for (int v = 1; v <= 3; v++) {
        put(-9, 1, v, Material.STONE_BRICKS);
        put(-7, 1, v, Material.STONE_BRICKS);
        put(-8, 2, v, Material.STONE_BRICK_SLAB);
      }
      put(-8, 1, 3, Material.IRON_BARS);
      for (int y = 3; y <= 11; y++) {
        put(-8, y, 2, Material.STONE_BRICKS);
      }
      directional(-5, 1, 3, Material.SPRUCE_STAIRS, 0, 1);
      directional(-4, 1, 3, Material.SPRUCE_STAIRS, 0, 1);
      for (int v : new int[] {5, 10, 15}) {
        for (int u : new int[] {-4, 4}) {
          for (int y = 6; y <= 8; y++) {
            put(u, y, v, Material.STRIPPED_DARK_OAK_LOG);
          }
          lantern(u, 5, v, true);
        }
      }
    }

    void expand() {
      blocks.putAll(HallExpansion.of(hall.layout()).edits(hall));
      if (hall.stonewatchBoards()) StonewatchInterior.stations(this, hall);
    }

    void station(Rank rank) {
      Point local = hall.localLectern(rank);
      int u = local.x();
      int v = local.z();
      Material signWood =
          switch (hall.layout()) {
            case RED_MESA, SUNSPIRE -> Material.ACACIA_WALL_SIGN;
            case WILLOWMERE -> Material.MANGROVE_WALL_SIGN;
            default -> Material.SPRUCE_WALL_SIGN;
          };
      Material banner =
          switch (rank) {
            case D -> Material.WHITE_WALL_BANNER;
            case C -> Material.GREEN_WALL_BANNER;
            case B -> Material.BLUE_WALL_BANNER;
            case A -> Material.YELLOW_WALL_BANNER;
            case S -> Material.RED_WALL_BANNER;
          };
      int sign = Integer.signum(u);
      int back = sign == 0 ? -1 : 0;
      int y = local.y();
      directional(u, y, v, Material.LECTERN, -sign, -back);
      Directional rankSign = (Directional) Bukkit.createBlockData(signWood);
      rankSign.setFacing(hall.rankSignFacing(rank));
      blocks.put(hall.rankSign(rank), rankSign);
      directional(u + sign, y + 3, v + back, banner, -sign, -back);
      Material plinth =
          switch (hall.layout()) {
            case TIDEGLASS -> Material.DARK_PRISMARINE;
            case SUNSPIRE -> Material.STRIPPED_ACACIA_WOOD;
            case WILLOWMERE -> Material.MANGROVE_PLANKS;
            case RED_MESA -> Material.ACACIA_PLANKS;
            case STONEWATCH -> Material.DARK_OAK_PLANKS;
            case FROSTLINE -> Material.POLISHED_DEEPSLATE;
          };
      put(u + sign, y, v + back, plinth);
      if (rank == Rank.A || rank == Rank.S) {
        Material trim =
            switch (hall.layout()) {
              case TIDEGLASS ->
                  rank == Rank.S ? Material.WAXED_OXIDIZED_CUT_COPPER : Material.PRISMARINE_BRICKS;
              case SUNSPIRE ->
                  rank == Rank.S ? Material.CHISELED_SANDSTONE : Material.CUT_SANDSTONE;
              case WILLOWMERE -> rank == Rank.S ? Material.CHISELED_TUFF : Material.MUD_BRICKS;
              case RED_MESA ->
                  rank == Rank.S ? Material.CHISELED_RED_SANDSTONE : Material.CUT_RED_SANDSTONE;
              case STONEWATCH ->
                  rank == Rank.S ? Material.CHISELED_STONE_BRICKS : Material.STONE_BRICKS;
              case FROSTLINE ->
                  rank == Rank.S ? Material.CHISELED_STONE_BRICKS : Material.POLISHED_ANDESITE;
            };
        for (int offset : new int[] {-1, 1}) {
          for (int level = y; level <= y + 3; level++) {
            put(u + sign - back * offset, level, v + back + Math.abs(sign) * offset, trim);
          }
        }
      }
    }
  }
}
