package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Banner;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lectern;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.persistence.PersistentDataType;

final class HallRemoval {
  private static final int VERSION = 3;
  private static final Pattern TRANSIENT_PROPERTIES =
      Pattern.compile("(open|powered|lit|occupied|has_book)=[^,\\]]+,?");

  private record Change(Point point, String before, String generated, String metadata) {}

  private record Record(int version, int boardVersion, List<Change> changes) {}

  record Result(
      int reverted, int skipped, boolean recorded, org.bukkit.util.BoundingBox footprint) {}

  private HallRemoval() {}

  /** Write both sides before the first block, book, sign or NPC is placed. */
  static void prepare(Path file, HallBuilder.Plan plan) throws IOException {
    prepare(file, plan, HallWork.INLINE);
  }

  static void prepare(Path file, HallBuilder.Plan plan, HallWork work) throws IOException {
    if (!Files.notExists(file)) throw new java.nio.file.FileAlreadyExistsException(file.toString());
    if (plan.edits().isEmpty())
      throw new IOException("Cannot record a hall without terrain edits.");
    var labels = HallBuilder.signLabels(plan.hall());
    HallStyle style = plan.hall().layout().style;
    var standards = work.main(() -> style.standards(plan.hall()));
    var defaults = new HashMap<String, String>();
    var changes = new java.util.ArrayList<Change>();
    work.each(
        plan.edits().entrySet(),
        () -> {},
        entry -> {
          Point p = entry.getKey();
          BlockData data = entry.getValue();
          String shape = data.getAsString();
          String metadata =
              defaults.computeIfAbsent(shape, ignored -> expectedMetadata(data, null));
          if (labels.containsKey(p)) metadata = expectedMetadata(data, labels.get(p));
          if (standards.contains(p)) metadata = HallMetadata.fingerprint(style.crest(data));
          changes.add(new Change(p, plan.before().get(p), shape, metadata));
        });
    HallJournal.atomicCreate(
        file,
        stream -> {
          try (var out = new DataOutputStream(new GZIPOutputStream(stream))) {
            out.writeInt(VERSION);
            out.writeUTF(plan.hall().blockRecordIdentity());
            out.writeInt(plan.hall().boardVersion());
            out.writeInt(changes.size());
            for (Change change : changes) {
              Point p = change.point();
              out.writeInt(p.x());
              out.writeInt(p.y());
              out.writeInt(p.z());
              out.writeUTF(change.before());
              out.writeUTF(change.generated());
              out.writeUTF(change.metadata());
            }
          }
        });
  }

  private static String expectedMetadata(BlockData data, List<String> label) {
    BlockState fresh = data.createBlockState();
    if (label != null) HallBuilder.label((Sign) fresh, label);
    String value = HallMetadata.fingerprint(fresh);
    if (value == null)
      throw new IllegalArgumentException(
          "Unrecognised hall block metadata for " + data.getMaterial());
    return value;
  }

  static Result undo(Path file, World world, Hall hall, boolean partialCreate) throws IOException {
    return undo(file, world, hall, partialCreate, volume -> {});
  }

  static Result undo(
      Path file,
      World world,
      Hall hall,
      boolean partialCreate,
      java.util.function.Consumer<org.bukkit.util.BoundingBox> checkProtection)
      throws IOException {
    return undo(file, world, hall, partialCreate, checkProtection, HallWork.INLINE);
  }

  static Result undo(
      Path file,
      World world,
      Hall hall,
      boolean partialCreate,
      java.util.function.Consumer<org.bukkit.util.BoundingBox> checkProtection,
      HallWork work)
      throws IOException {
    boolean recorded = !Files.notExists(file);
    if (!recorded && (partialCreate || hall.requiresOriginalTerrain())) {
      throw new IOException(
          "Missing original terrain for "
              + hall.id()
              + ". Restore "
              + file.getFileName()
              + " from backup before retrying.");
    }
    Record record =
        recorded
            ? read(file, hall)
            : work.main(() -> new Record(0, hall.boardVersion(), blueprints(hall)));
    boolean mixed =
        work.main(
            () ->
                !partialCreate
                    && hall.boardVersion() < hall.layout().boardVersion()
                    && HallBoardUpdate.markers(world, hall).has(HallBoardUpdate.marker(hall)));
    HallBoardUpdate boards =
        mixed || !partialCreate && record.boardVersion() < hall.boardVersion()
            ? work.main(() -> new HallBoardUpdate(hall))
            : null;
    Map<Point, Change> changes = new LinkedHashMap<>();
    for (Change change : record.changes()) changes.put(change.point(), change);
    work.step(
        () -> {
          if (boards != null) {
            boards.edits.forEach(
                (p, edit) -> {
                  // prepare() omitted points already equal to the old blueprint. Their original
                  // material matters just as much as recorded terrain under the old stations.
                  String before =
                      recorded && hall.layout() == HallLayout.WILLOWMERE
                          ? edit.previous().data().getAsString()
                          : "minecraft:air";
                  retrofit(changes, p, edit.replacement().data(), before, null);
                });
          }
          if (!partialCreate && hall.layout() == HallLayout.STONEWATCH) {
            for (HallFixture fixture : StonewatchInterior.FIXTURES) {
              Point p = hall.at(fixture.position());
              var chunk = world.getChunkAt(p.x() >> 4, p.z() >> 4);
              byte marker =
                  chunk
                      .getPersistentDataContainer()
                      .getOrDefault(
                          StonewatchInterior.marker(hall, fixture.position()),
                          org.bukkit.persistence.PersistentDataType.BYTE,
                          (byte) 0);
              if (marker == HallFixture.PLACED)
                retrofit(changes, p, fixture.blockData(hall.facing()), "minecraft:air", null);
              else if (!recorded) changes.remove(p);
            }
          }
          if (!partialCreate) {
            HallStyle style = hall.layout().style;
            for (HallFixture fixture : style.fixtures) {
              Point p = hall.at(fixture.position());
              var markers = world.getChunkAt(p.x() >> 4, p.z() >> 4).getPersistentDataContainer();
              if (markers.getOrDefault(
                      HallStyle.marker(hall, fixture.position()), PersistentDataType.BYTE, (byte) 0)
                  == HallFixture.PLACED) {
                retrofit(
                    changes,
                    p,
                    fixture.blockData(hall.facing()),
                    "minecraft:air",
                    fixture.material() == style.banner ? style : null);
              }
            }
            // Restyling a stock banner only changes its expected layers; its original terrain and
            // ownership still apply.
            for (HallFixture fixture : style.stockStandards()) {
              Point p = hall.at(fixture.position());
              if (!changes.containsKey(p)) continue;
              var markers = world.getChunkAt(p.x() >> 4, p.z() >> 4).getPersistentDataContainer();
              if (markers.getOrDefault(
                      HallStyle.marker(hall, fixture.position()), PersistentDataType.BYTE, (byte) 0)
                  == HallFixture.PLACED) {
                retrofit(
                    changes, p, fixture.blockData(hall.facing()), changes.get(p).before(), style);
              }
            }
          }
        });
    // Older undo records can still describe the removed second bed. A matching bed
    // here may have been placed by a player after the room was converted.
    var formerBeds =
        record.version() == 1 && hall.layout() == HallLayout.FROSTLINE
            ? FrostlineHall.formerBedPositions(hall)
            : java.util.Set.<Point>of();
    int[] skipped = {0}, reverted = {0};
    var restore = new LinkedHashMap<Point, BlockData>();
    // Finish all synchronous chunk loads before taking snapshots: a ChunkLoad listener
    // can change another block, a claim or an occupant in this same transaction.
    Point desk = hall.at(hall.layout().receptionist);
    var volume = HallSiteChecks.bounds(changes.isEmpty() ? List.of(desk) : changes.keySet());
    volume.union(desk.x(), desk.y(), desk.z()).union(desk.x() + 1, desk.y() + 1, desk.z() + 1);
    var loaded = new java.util.HashSet<Long>();
    for (Point p : changes.keySet()) {
      int cx = p.x() >> 4, cz = p.z() >> 4;
      loaded.add(org.bukkit.Chunk.getChunkKey(cx, cz));
    }
    work.each(loaded, () -> {}, key -> world.getChunkAt((int) (long) key, (int) (key >> 32)));
    var labels = HallBuilder.signLabels(hall);
    var ordered = List.copyOf(changes.values()).reversed();
    work.each(
        ordered,
        () -> {},
        change -> {
          if (restorable(
              world,
              hall,
              partialCreate,
              record,
              mixed,
              boards,
              formerBeds,
              labels,
              change,
              skipped)) restore.put(change.point(), Bukkit.createBlockData(change.before()));
        });
    // Chunk loads and tile reads above can run listeners. Take the live checks after those
    // reads and before the first write, including on a retry of an interrupted restore.
    HallWork.Action guard =
        () -> {
          checkProtection.accept(volume);
          checkPlayers(world, restore);
        };
    // Re-read ownership and tile contents at the point of mutation. Maintenance or
    // another plugin can legitimately change them between slices.
    work.step(guard);
    work.each(
        restore.entrySet(),
        guard,
        edit -> {
          var point = edit.getKey();
          if (work != HallWork.INLINE
              && !restorable(
                  world,
                  hall,
                  partialCreate,
                  record,
                  mixed,
                  boards,
                  formerBeds,
                  labels,
                  changes.get(point),
                  skipped)) return;
          var block = HallBuilder.block(world, point);
          block.setBlockData(edit.getValue(), false);
          if (!block.getBlockData().getAsString().equals(edit.getValue().getAsString()))
            throw new IOException("Terrain restoration failed at " + point);
          reverted[0]++;
        });
    return new Result(reverted[0], skipped[0], recorded, volume);
  }

  private static void checkPlayers(World world, Map<Point, BlockData> restore) throws Occupied {
    for (var player : world.getPlayers()) {
      var box = player.getBoundingBox();
      for (int x = box.getMin().getBlockX(); x < box.getMaxX(); x++)
        for (int y = box.getMin().getBlockY(); y < box.getMaxY(); y++)
          for (int z = box.getMin().getBlockZ(); z < box.getMaxZ(); z++) {
            Point point = new Point(x, y, z);
            if (restore.containsKey(point)) throw new Occupied(point, "Player");
          }
    }
  }

  private static boolean restorable(
      World world,
      Hall hall,
      boolean partialCreate,
      Record record,
      boolean mixed,
      HallBoardUpdate boards,
      java.util.Set<Point> formerBeds,
      Map<Point, List<String>> labels,
      Change change,
      int[] skipped)
      throws Occupied {
    var block = HallBuilder.block(world, change.point());
    BlockState state = block.getState();
    var shape = state.getBlockData();
    String actual = shape.getAsString();
    if (actual.equals(change.before())
        || change.before().equals("minecraft:air") && state.getType().isAir()) return false;
    // A held light temporarily masks the air that excavation produced. Wait for its owner
    // to restore that cell, so the final undo still restores the buried terrain.
    if (state.getType() == org.bukkit.Material.LIGHT && change.generated().equals("minecraft:air"))
      throw new Occupied(change.point(), "Temporary light");
    if (shape instanceof org.bukkit.block.data.type.Bed bed && bed.isOccupied())
      throw new Occupied(change.point(), "Occupied bed");
    boolean matches =
        sameShape(actual, change.generated())
            && matchesMetadata(
                state, hall, change, labels.get(change.point()), record.version(), partialCreate);
    var board = boards == null ? null : boards.edits.get(change.point());
    if (board != null) {
      matches =
          board.replacement().matches(state, boards.newHall)
              || hall.layout() == HallLayout.FROSTLINE && board.replacement().emptyLectern(state)
              || mixed
                  && (board.previous().matches(state, boards.oldHall) || board.intermediate(state));
    }
    if (!matches
        || formerBeds.contains(change.point()) && state.getType() == org.bukkit.Material.BLUE_BED) {
      skipped[0]++;
      return false;
    }
    return true;
  }

  static final class Occupied extends IOException {
    final Point point;

    Occupied(Point point, String reason) {
      super(reason + " at " + point + ". Restoration will retry once clear.");
      this.point = point;
    }
  }

  static boolean stillOccupied(World world, Point p) {
    if (!world.isChunkLoaded(p.x() >> 4, p.z() >> 4)) return false;
    var block = HallBuilder.block(world, p);
    if (block.getType() == org.bukkit.Material.LIGHT
        || block.getBlockData() instanceof org.bukkit.block.data.type.Bed bed && bed.isOccupied())
      return true;
    var cell = HallSiteChecks.bounds(List.of(p));
    return world.getPlayers().stream().anyMatch(player -> player.getBoundingBox().overlaps(cell));
  }

  private static void retrofit(
      Map<Point, Change> changes,
      Point p,
      BlockData replacement,
      String original,
      HallStyle crest) {
    Change previous = changes.get(p);
    String before = previous == null ? original : previous.before();
    String metadata =
        crest == null
            ? expectedMetadata(replacement, null)
            : HallMetadata.fingerprint(crest.crest(replacement));
    changes.put(p, new Change(p, before, replacement.getAsString(), metadata));
  }

  static void verifyRecord(Path file, Hall hall) throws IOException {
    read(file, hall);
  }

  private static Record read(Path file, Hall hall) throws IOException {
    try (DataInputStream in =
        new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
      int version = in.readInt();
      if ((version < 1 || version > VERSION) || !in.readUTF().equals(hall.blockRecordIdentity())) {
        throw new IOException("The original block record does not match this hall.");
      }
      // dev.22 wrote v2 metadata and current Frostline boards, but still built old Willowmere
      // boards.
      int boardVersion =
          version >= 3
              ? in.readInt()
              : version == 2 && hall.layout() == HallLayout.FROSTLINE ? 2 : 1;
      if (boardVersion < 1 || boardVersion > hall.layout().boardVersion())
        throw new IOException("Unknown original board layout version");
      int size = in.readInt();
      if (size <= 0 || size > 100_000)
        throw new IOException("The original block record is invalid.");
      List<Change> changes = new ArrayList<>(size);
      var seen = java.util.HashSet.<Point>newHashSet(size);
      for (int i = 0; i < size; i++) {
        var point = new Point(in.readInt(), in.readInt(), in.readInt());
        if (!seen.add(point))
          throw new IOException("Duplicate point in hall block record: " + point);
        changes.add(new Change(point, in.readUTF(), in.readUTF(), in.readUTF()));
      }
      if (in.read() != -1) throw new IOException("Trailing data in hall block record");
      return new Record(version, boardVersion, changes);
    }
  }

  private static List<Change> blueprints(Hall hall) {
    return HallBuilder.blueprint(hall).entrySet().stream()
        .filter(entry -> !entry.getValue().getMaterial().isAir())
        .map(
            entry ->
                new Change(entry.getKey(), "minecraft:air", entry.getValue().getAsString(), ""))
        .toList();
  }

  static boolean sameShape(String actual, String generated) {
    return actual.equals(generated) || normalized(actual).equals(normalized(generated));
  }

  private static String normalized(String data) {
    // Sunspire's detector updates with daylight. Its inversion and tile metadata still matter.
    if (data.startsWith("minecraft:daylight_detector[")) {
      return data.replaceFirst("power=[0-9]+", "power=0");
    }
    return TRANSIENT_PROPERTIES.matcher(data).replaceAll("").replace(",]", "]").replace("[]", "");
  }

  private static boolean matchesMetadata(
      BlockState state,
      Hall hall,
      Change change,
      List<String> label,
      int version,
      boolean partialCreate) {
    if (!(state instanceof TileState)) return true;
    String actual = HallMetadata.fingerprint(state);
    if (actual == null) return false;
    if (state instanceof Lectern lectern) {
      var book = lectern.getSnapshotInventory().getItem(0);
      if (book != null && !book.isEmpty()) {
        boolean guildBook = false;
        for (Rank rank : Rank.values()) {
          if (hall.lectern(rank).equals(change.point()))
            guildBook = HallBuilder.boardBook(hall, rank).equals(book);
        }
        if (!guildBook) return false;
      }
    }
    // Retrofitted standards carry an exact fingerprint even for a pre-fingerprint hall.
    if (version >= 2 || state instanceof Banner && !change.metadata().isEmpty()) {
      if (actual.equals(change.metadata())) return true;
      if (!partialCreate) return false;
    }
    if (state instanceof Sign sign && !partialCreate) {
      if (version == 1 && !HallMetadata.signText(sign).equals(change.metadata())) return false;
      return label != null && HallMetadata.generatedSign(sign, label);
    }
    // A partial placement may have an unstocked board or an unlabelled sign. Legacy records
    // have no tile fingerprint: only a known, pristine default can be safely removed.
    return actual.equals(HallMetadata.fingerprint(state.getBlockData().createBlockState()));
  }
}
