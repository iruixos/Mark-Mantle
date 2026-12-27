package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable.AttachedFace;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.sign.Side;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

final class RecyclingStations {
  static final Material INPUT = Material.OXIDIZED_COPPER_CHEST,
      OUTPUT = Material.WAXED_COPPER_CHEST;
  static final Material BUTTON = Material.POLISHED_BLACKSTONE_BUTTON,
      SIGN = Material.DARK_OAK_WALL_SIGN;
  private static final NamespacedKey MARK = MarkAndMantle.guildKey("recycling-station");

  private enum Wall {
    LEFT(-1, 0),
    RIGHT(1, 0),
    FRONT(0, -1),
    REAR(0, 1);
    final int x, z;

    Wall(int x, int z) {
      this.x = x;
      this.z = z;
    }
  }

  private record Mount(int u, int v, Wall wall, int signSide) {}

  record Spot(Hall hall, Point chest, Point button, Point sign, BlockFace facing) {
    static Spot at(Hall hall, int index) {
      Mount[] places =
          switch (hall.layout()) {
            case FROSTLINE ->
                new Mount[] {
                  new Mount(6, 7, Wall.RIGHT, 1),
                  new Mount(-5, 13, Wall.REAR, -1),
                  new Mount(5, 13, Wall.REAR, 1)
                };
            case RED_MESA ->
                new Mount[] {
                  new Mount(-4, 4, Wall.FRONT, 1),
                  new Mount(4, 4, Wall.FRONT, -1),
                  new Mount(-12, 6, Wall.LEFT, 1)
                };
            case STONEWATCH ->
                new Mount[] {
                  new Mount(-5, 16, Wall.REAR, -1),
                  new Mount(5, 16, Wall.REAR, 1),
                  new Mount(9, 5, Wall.RIGHT, 1)
                };
            case SUNSPIRE ->
                new Mount[] {
                  new Mount(-11, 9, Wall.LEFT, -1),
                  new Mount(11, 11, Wall.RIGHT, -1),
                  new Mount(-3, 3, Wall.FRONT, 1)
                };
            case TIDEGLASS ->
                new Mount[] {
                  new Mount(-5, 5, Wall.FRONT, 1),
                  new Mount(-3, 5, Wall.FRONT, 1),
                  new Mount(5, 5, Wall.FRONT, -1)
                };
            case WILLOWMERE ->
                new Mount[] {
                  new Mount(-9, 11, Wall.LEFT, 1),
                  new Mount(9, 11, Wall.RIGHT, 1),
                  new Mount(-3, 22, Wall.REAR, -1)
                };
          };
      return mounted(hall, places[index]);
    }

    static Spot previousWall(Hall hall, int index) {
      if (hall.layout() != HallLayout.TIDEGLASS) return at(hall, index);
      Mount[] previous = {
        new Mount(-9, 8, Wall.LEFT, 1),
        new Mount(9, 8, Wall.RIGHT, -1),
        new Mount(-9, 15, Wall.LEFT, 1)
      };
      return mounted(hall, previous[index]);
    }

    private static Spot mounted(Hall hall, Mount m) {
      Point sign = hall.at(new Point(m.u + m.wall.z * m.signSide, 2, m.v - m.wall.x * m.signSide));
      return new Spot(
          hall,
          hall.at(new Point(m.u, 1, m.v)),
          hall.at(new Point(m.u, 2, m.v)),
          sign,
          hall.facing().direction(-m.wall.x, -m.wall.z));
    }

    static Spot floor(Hall hall, int index) {
      int[][] sites =
          switch (hall.layout()) {
            case FROSTLINE -> new int[][] {{-4, 4}, {3, 4}, {3, 10}};
            case RED_MESA -> new int[][] {{7, 6}, {-8, 6}, {7, 8}};
            case STONEWATCH -> new int[][] {{4, 4}, {-6, 4}, {5, 6}};
            case SUNSPIRE -> new int[][] {{6, 4}, {-7, 4}, {5, 6}};
            case TIDEGLASS -> new int[][] {{5, 6}, {-6, 6}, {5, 8}};
            case WILLOWMERE -> new int[][] {{3, 4}, {5, 6}, {-5, 6}};
          };
      int[] p = sites[index];
      return new Spot(
          hall,
          hall.at(new Point(p[0], 1, p[1])),
          hall.at(new Point(p[0] + 1, 1, p[1])),
          null,
          hall.facing().direction(0, -1));
    }

    List<Point> points() {
      return sign == null ? List.of(chest, button) : List.of(chest, button, sign);
    }

    boolean loaded(World world) {
      for (Point p : points()) {
        if (!world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) return false;
        if (sign != null)
          for (int offset : List.of(-1, 1))
            if (!world.isChunkLoaded(
                (p.x() + offset * facing.getModX()) >> 4, (p.z() + offset * facing.getModZ()) >> 4))
              return false;
      }
      return true;
    }

    Block chest(World world) {
      return HallBuilder.block(world, chest);
    }

    Block button(World world) {
      return HallBuilder.block(world, button);
    }

    BoundingBox box() {
      var box = cell(chest).union(cell(button));
      return sign == null ? box : box.union(cell(sign));
    }

    private static BoundingBox cell(Point p) {
      return new BoundingBox(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1);
    }

    boolean owns(Block block) {
      return block.getState(false) instanceof Chest tile && marked(tile);
    }

    private boolean marked(TileState tile) {
      return hall.blockRecordIdentity()
          .equals(tile.getPersistentDataContainer().get(MARK, PersistentDataType.STRING));
    }

    private void mark(TileState tile) {
      tile.getPersistentDataContainer()
          .set(MARK, PersistentDataType.STRING, hall.blockRecordIdentity());
    }

    boolean ownsSign(Block block) {
      return block.getType() == SIGN && block.getState(false) instanceof Sign tile && marked(tile);
    }

    boolean buttonMatches(Block block) {
      return block.getType() == BUTTON
          && block.getBlockData() instanceof Switch sw
          && sw.getAttachedFace() == (sign == null ? AttachedFace.FLOOR : AttachedFace.WALL)
          && sw.getFacing() == facing;
    }

    boolean idlePhysicalChest(Block block) {
      var storage = ((Chest) block.getState(false)).getBlockInventory();
      return storage.isEmpty() && storage.getViewers().isEmpty();
    }
  }

  // Keep the RC5 floor and RC6 wall coordinates recoverable until all three fixtures have moved.
  private record Anchor(Integer floor, Integer wall, Integer frontWall) {
    Integer destination(Hall hall) {
      return hall.layout() == HallLayout.TIDEGLASS ? frontWall : wall;
    }

    Anchor withDestination(Hall hall, int i) {
      return hall.layout() == HallLayout.TIDEGLASS
          ? new Anchor(floor, wall, i)
          : new Anchor(floor, i, null);
    }

    List<Spot> previous(Hall hall) {
      List<Spot> sources = new ArrayList<>(2);
      if (floor != null) sources.add(Spot.floor(hall, floor));
      if (hall.layout() == HallLayout.TIDEGLASS && wall != null)
        sources.add(Spot.previousWall(hall, wall));
      return sources;
    }
  }

  private static final Anchor EMPTY = new Anchor(null, null, null);
  private final MarkAndMantle plugin;
  private final RecyclingLedger ledger;
  private final Path file;
  private final Map<String, Anchor> anchors = new TreeMap<>();
  private final Map<Location, Spot> indexed = new HashMap<>();
  private boolean publishingAnchor;
  private final Set<Hall> deferred = new java.util.LinkedHashSet<>();
  private final Set<String> reported = new HashSet<>();
  private final Map<Spot, Object> closingLids = new HashMap<>();

  RecyclingStations(MarkAndMantle plugin, RecyclingLedger ledger, Path directory)
      throws IOException, InvalidConfigurationException {
    this.plugin = plugin;
    this.ledger = ledger;
    file = directory.resolve("stations.yml");
    if (!Files.exists(file)) return;
    var yaml = new YamlConfiguration();
    yaml.load(file.toFile());
    for (String key : yaml.getKeys(false)) {
      UUID.fromString(key);
      Integer floor = indexAt(yaml, yaml.isInt(key) ? key : key + ".floor");
      Integer wall = indexAt(yaml, key + ".wall");
      Integer front = indexAt(yaml, key + ".front-wall");
      if (floor == null && wall == null && front == null)
        throw new IOException("Missing recycling station location in " + file);
      anchors.put(key, new Anchor(floor, wall, front));
    }
  }

  private static Integer indexAt(YamlConfiguration yaml, String path) throws IOException {
    if (!yaml.contains(path)) return null;
    if (!yaml.isInt(path) || yaml.getInt(path) < 0 || yaml.getInt(path) > 2)
      throw new IOException("Invalid recycling station location at " + path);
    return yaml.getInt(path);
  }

  private static String key(Hall hall) {
    return UUID.nameUUIDFromBytes(
            hall.blockRecordIdentity().getBytes(java.nio.charset.StandardCharsets.UTF_8))
        .toString();
  }

  private void saveAnchor(String key, Anchor next) throws IOException {
    var updated = new TreeMap<>(anchors);
    if (next == null) updated.remove(key);
    else updated.put(key, next);
    writeAnchors(updated);
    anchors.clear();
    anchors.putAll(updated);
  }

  private void writeAnchors(Map<String, Anchor> updated) throws IOException {
    var yaml = new YamlConfiguration();
    updated.forEach(
        (id, a) -> {
          if (a.floor != null) yaml.set(id + ".floor", a.floor);
          if (a.wall != null) yaml.set(id + ".wall", a.wall);
          if (a.frontWall != null) yaml.set(id + ".front-wall", a.frontWall);
        });
    GuildData.saveYaml(yaml, file);
  }

  private void saveAnchor(String key, Anchor next, HallWork work) throws IOException {
    var updated =
        work.main(
            () -> {
              if (next != null && anchors.containsKey(key)) return null;
              var snapshot = new TreeMap<>(anchors);
              if (next == null) snapshot.remove(key);
              else snapshot.put(key, next);
              publishingAnchor = true;
              return snapshot;
            });
    if (updated == null) return;
    try {
      writeAnchors(updated);
      work.step(
          () -> {
            anchors.clear();
            anchors.putAll(updated);
          });
    } finally {
      work.step(
          () -> {
            publishingAnchor = false;
            if (!deferred.isEmpty()) {
              var resume = List.copyOf(deferred);
              deferred.clear();
              org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> resume.forEach(this::ensure));
            }
          });
    }
  }

  void ensureNew(World world, Hall hall, HallWork work) throws IOException {
    String key = key(hall);
    Anchor chosen =
        work.main(
            () -> {
              if (anchors.containsKey(key) || !plugin.editableHall(hall)) return null;
              for (int i = 0; i < 3; i++) {
                Spot spot = Spot.at(hall, i);
                if (!spot.loaded(world)) {
                  if (hall.layout() == HallLayout.TIDEGLASS) return null;
                } else if (usable(world, spot, false, List.of())) {
                  return EMPTY.withDestination(hall, i);
                }
              }
              return null;
            });
    if (chosen != null) saveAnchor(key, chosen, work);
    work.step(() -> ensure(hall));
  }

  private static List<Spot> recorded(Hall hall, Anchor a) {
    if (a == null) return List.of();
    List<Spot> result = a.previous(hall);
    if (a.destination(hall) != null) result.add(Spot.at(hall, a.destination(hall)));
    return result;
  }

  void registerSaved(Hall hall) {
    World world = Bukkit.getWorld(hall.world());
    if (world != null) for (Spot spot : recorded(hall, anchors.get(key(hall)))) index(world, spot);
  }

  private void index(World world, Spot spot) {
    for (Point p : spot.points()) indexed.put(new Location(world, p.x(), p.y(), p.z()), spot);
  }

  private void unindex(World world, Spot spot) {
    for (Point p : spot.points()) indexed.remove(new Location(world, p.x(), p.y(), p.z()), spot);
  }

  Spot at(Block b) {
    return b == null ? null : indexed.get(b.getLocation());
  }

  boolean serving(Spot spot) {
    Anchor a = anchors.get(key(spot.hall));
    if (a == null) return false;
    World world = Bukkit.getWorld(spot.hall.world());
    if (world == null) return false;
    for (Spot old : a.previous(spot.hall)) {
      if (!old.loaded(world)) return false;
      if (old.owns(old.chest(world)) && old.buttonMatches(old.button(world)))
        return old.equals(spot);
    }
    Integer i = a.destination(spot.hall);
    return i != null && spot.equals(Spot.at(spot.hall, i));
  }

  boolean fixture(Block b) {
    Spot spot = at(b);
    return spot != null && (spot.owns(b) || spot.ownsSign(b) || spot.buttonMatches(b));
  }

  boolean isButton(Block b) {
    Spot spot = at(b);
    return spot != null && spot.buttonMatches(b);
  }

  boolean protectedBlock(Block b) {
    if (fixture(b) || fixture(b.getRelative(BlockFace.UP))) return true;
    for (var face : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)) {
      Location at = b.getLocation().add(face.getModX(), 0, face.getModZ());
      Spot s = indexed.get(at);
      if (s != null && s.sign != null && s.facing == face && fixture(at.getBlock())) return true;
    }
    return false;
  }

  private boolean usable(World world, Spot s, boolean recorded, List<Spot> previous) {
    Block chest = s.chest(world), button = s.button(world), sign = HallBuilder.block(world, s.sign);
    boolean owned = s.owns(chest), markedSign = s.ownsSign(sign);
    if (!owned && !chest.getType().isAir() || !markedSign && !sign.getType().isAir()) return false;
    boolean hasButton = recorded && s.buttonMatches(button);
    if (!hasButton && !button.getType().isAir()) return false;
    if (owned && !s.idlePhysicalChest(chest)) return false;
    if (owned && hasButton && markedSign) return true;
    var back = s.facing.getOppositeFace();
    for (Block b : List.of(chest, button, sign)) {
      if (!b.getRelative(back).getBlockData().isFaceSturdy(s.facing, BlockSupport.FULL))
        return false;
      Block approach = b.getRelative(s.facing);
      if (!approach.getType().isAir()
          && !(previous.contains(at(approach)) && ownedFixture(approach))) return false;
    }
    if (!chest
        .getRelative(BlockFace.DOWN)
        .getBlockData()
        .isFaceSturdy(BlockFace.UP, BlockSupport.FULL)) return false;
    return world.getNearbyEntities(s.box()).isEmpty()
        && plugin.bountyStructures().protection().registeredRegion(world, s.box()) == null;
  }

  void ensure(Hall hall) {
    if (publishingAnchor) {
      deferred.add(hall);
      return;
    }
    World world = Bukkit.getWorld(hall.world());
    if (world == null || !plugin.editableHall(hall)) return;
    String key = key(hall);
    Anchor a = anchors.getOrDefault(key, EMPTY);
    var sale = ledger.active(hall.blockRecordIdentity());
    try {
      List<Spot> previous = a.previous(hall);
      for (Spot old : previous) {
        if (!old.loaded(world)) return;
        Block chest = old.chest(world);
        if (old.owns(chest)) {
          index(world, old);
          if (!old.idlePhysicalChest(chest)) return;
          if (old.buttonMatches(old.button(world))) {
            if (!writeChest(chest, old, sale)) return;
            if (old.sign != null && old.ownsSign(HallBuilder.block(world, old.sign)))
              writeSign(HallBuilder.block(world, old.sign), old, sale);
          }
          if (lidMoving(old, chest)) return;
        }
        if (old.points().stream()
                .map(point -> HallBuilder.block(world, point))
                .anyMatch(this::ownedFixture)
            && plugin.bountyStructures().protection().registeredRegion(world, old.box()) != null)
          return;
      }
      boolean loaded = true;
      Integer selected = a.destination(hall);
      for (int i = 0; i < 3; i++) {
        if (selected != null && i != selected) continue;
        Spot s = Spot.at(hall, i);
        if (!s.loaded(world)) {
          // Inspect Tideglass's designated front pillar before committing to a fallback.
          if (hall.layout() == HallLayout.TIDEGLASS) return;
          loaded = false;
          continue;
        }
        if (!usable(world, s, selected != null, previous)) continue;
        if (selected == null) saveAnchor(key, a.withDestination(hall, i));
        index(world, s);
        if (!writeChest(s.chest(world), s, sale)) return;
        Block button = s.button(world);
        if (button.getType().isAir()) {
          var sw = (Switch) BUTTON.createBlockData();
          sw.setAttachedFace(AttachedFace.WALL);
          sw.setFacing(s.facing);
          button.setBlockData(sw, false);
        }
        writeSign(HallBuilder.block(world, s.sign), s, sale);
        if (!previous.isEmpty()) {
          for (Spot old : previous) clear(world, old);
          world.save(true);
          saveAnchor(key, EMPTY.withDestination(hall, i));
          for (Spot old : previous) unindex(world, old);
        }
        reported.remove(key);
        return;
      }
      if (loaded && reported.add(key))
        plugin
            .getLogger()
            .warning(
                "Check the recycling station wall spaces at " + hall.id() + " (see INSTALL.md).");
    } catch (RuntimeException | IOException failure) {
      if (reported.add(key))
        plugin
            .getLogger()
            .log(
                java.util.logging.Level.WARNING,
                "Could not update recycling station at " + hall.id(),
                failure);
    }
  }

  private boolean ownedFixture(Block block) {
    Spot s = at(block);
    return s != null
        && (s.owns(block)
            || s.ownsSign(block)
            || s.buttonMatches(block) && s.owns(s.chest(block.getWorld())));
  }

  private boolean lidMoving(Spot s, Block block) {
    return closingLids.containsKey(s)
        || (block.getState(false) instanceof Chest tile && tile.isOpen());
  }

  boolean changingChest(Spot s, World world) {
    return closingLids.containsKey(s)
        && s.loaded(world)
        && s.chest(world).getType()
            != (ledger.active(s.hall.blockRecordIdentity()) == null ? INPUT : OUTPUT);
  }

  private Chest liveChest(Spot s) {
    World world = Bukkit.getWorld(s.hall.world());
    if (world == null || !world.isChunkLoaded(s.chest.x() >> 4, s.chest.z() >> 4)) return null;
    Block block = s.chest(world);
    return block.getState(false) instanceof Chest tile && s.marked(tile) ? tile : null;
  }

  void openLid(Spot s) {
    Chest tile = liveChest(s);
    if (tile == null) return;
    closingLids.remove(s);
    tile.open();
  }

  void closeLid(Spot s, boolean stopping) {
    Chest tile = liveChest(s);
    if (tile == null || !tile.isOpen()) return;
    tile.close();
    if (stopping) return;
    // Replacing a chest block mid-animation makes the client discard its old lid.
    Object transition = new Object();
    closingLids.put(s, transition);
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (closingLids.remove(s, transition)) ensure(s.hall);
            },
            10L);
  }

  private boolean writeChest(Block block, Spot s, RecyclingLedger.Sale sale) throws IOException {
    Material wanted = sale == null ? INPUT : OUTPUT;
    if (s.owns(block)) {
      if (block.getType() == wanted) return true;
      if (lidMoving(s, block)) return false;
    }
    var shape = (org.bukkit.block.data.type.Chest) wanted.createBlockData();
    shape.setFacing(s.facing);
    block.setBlockData(shape, false);
    var tile = (Chest) block.getState();
    s.mark(tile);
    tile.customName(Component.text("Guild Gear Recycling"));
    if (!tile.update(false, false))
      throw new IOException("Recycling chest changed during installation.");
    return true;
  }

  private static void writeSign(Block block, Spot s, RecyclingLedger.Sale sale) throws IOException {
    boolean fresh = block.getType().isAir();
    if (fresh) {
      var shape = (Directional) SIGN.createBlockData();
      shape.setFacing(s.facing);
      block.setBlockData(shape, false);
    }
    var tile = (Sign) block.getState();
    var side = tile.getSide(Side.FRONT);
    String claimant = "";
    if (sale != null) {
      if (System.currentTimeMillis() >= sale.privateUntil()) claimant = "Free to Public";
      else if (sale.ownerName() != null) claimant = sale.ownerName();
      else
        claimant =
            Objects.requireNonNullElse(Bukkit.getOfflinePlayer(sale.owner()).getName(), "Reserved");
    }
    List<Component> lines =
        List.of(
            Component.text(sale == null ? "Press for quote" : "Open the chest"),
            Component.text("Gear Recycle"),
            sale == null
                ? Component.text("Ready", NamedTextColor.GREEN)
                : Component.text("Claim Payout", NamedTextColor.GOLD),
            claimant.isEmpty() ? Component.empty() : Component.text(claimant));
    if (!fresh && tile.isWaxed() && side.isGlowingText() && side.lines().equals(lines)) return;
    s.mark(tile);
    tile.setWaxed(true);
    side.setGlowingText(true);
    for (int i = 0; i < lines.size(); i++) side.line(i, lines.get(i));
    if (!tile.update(false, false))
      throw new IOException("Recycling sign changed during installation.");
  }

  private static void clear(World world, Spot spot) throws IOException {
    Block chest = spot.chest(world);
    Block sign = spot.sign == null ? null : HallBuilder.block(world, spot.sign);
    boolean ownedChest = spot.owns(chest);
    boolean ownedSign = sign != null && spot.ownsSign(sign);
    if (ownedChest && !spot.idlePhysicalChest(chest))
      throw new IOException("Empty the physical recycling chest and close it first.");
    if (ownedChest || ownedSign) {
      Block button = spot.button(world);
      if (spot.buttonMatches(button)) button.setType(Material.AIR, false);
    }
    if (ownedChest) chest.setType(Material.AIR, false);
    if (ownedSign) sign.setType(Material.AIR, false);
  }

  void remove(World world, Hall hall, java.util.function.Consumer<BoundingBox> check)
      throws IOException {
    remove(world, hall, check, HallWork.INLINE);
  }

  void remove(World world, Hall hall, java.util.function.Consumer<BoundingBox> check, HallWork work)
      throws IOException {
    String key = key(hall);
    var spots = work.main(() -> recorded(hall, anchors.get(key)));
    if (spots.isEmpty()) return;
    work.step(
        () -> {
          if (ledger.active(hall.blockRecordIdentity()) != null)
            throw new IOException("Collect the remaining recycling payout first.");
          var area = spots.getFirst().box();
          for (Spot s : spots) {
            area.union(s.box());
            if (s.owns(s.chest(world)) && !s.idlePhysicalChest(s.chest(world)))
              throw new IOException("Empty the physical recycling chest and close it first.");
          }
          check.accept(area);
          for (Spot s : spots) clear(world, s);
        });
    if (work == HallWork.INLINE) world.save(true);
    else HallWorldSave.flush(world, work);
    saveAnchor(key, null, work);
    work.step(
        () -> {
          for (Spot s : spots) unindex(world, s);
        });
  }
}
