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
  private static final int VERSION = 5;
  private static final Pattern TRANSIENT_PROPERTIES =
      Pattern.compile("(open|powered|lit|occupied|has_book)=[^,\\]]+,?");

  record Change(Point point, String before, String generated, String metadata) {}

  // v4 added the sparse expansion layer. v5 also records corrections to existing
  // v2 halls. Keep each pre-image for crash replay and the earliest one for removal.
  record Record(
      int version,
      int boardVersion,
      List<Change> changes,
      int structureVersion,
      List<Change> expansion,
      List<Change> fittings) {
    Record(int version, int boardVersion, List<Change> changes) {
      this(version, boardVersion, changes, 1, List.of(), List.of());
    }

    Record expand(int target, List<Change> edits) {
      if (target <= structureVersion || target > 3)
        throw new IllegalArgumentException("Invalid expansion revision");
      if (structureVersion == 2)
        return new Record(version, boardVersion, changes, target, expansion, List.copyOf(edits));
      if (edits.isEmpty()) throw new IllegalArgumentException("Missing expansion layer");
      return new Record(version, boardVersion, changes, target, List.copyOf(edits), List.of());
    }

    boolean canResume(Hall hall) {
      if (structureVersion <= hall.structureVersion()
          || structureVersion > hall.layout().structureVersion()) return false;
      // A v2 hall may need zero edits if its owner has already corrected the fittings.
      // A v1 hall must have its own expansion layer, with no later repair mixed in.
      return hall.hasExpansion() || (!expansion.isEmpty() && fittings.isEmpty());
    }
  }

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
    var changes = describe(plan.hall(), plan.edits(), plan.before(), work);
    var record =
        new Record(
            3,
            plan.hall().boardVersion(),
            changes,
            plan.hall().structureVersion(),
            List.of(),
            List.of());
    HallJournal.atomicCreate(file, stream -> write(stream, plan.hall(), record));
  }

  static List<Change> describe(
      Hall hall, Map<Point, BlockData> edits, Map<Point, String> before, HallWork work)
      throws IOException {
    var labels = HallBuilder.signLabels(hall);
    HallStyle style = hall.layout().style;
    var standards = work.main(() -> style.standards(hall));
    var defaults = new HashMap<String, String>();
    var changes = new ArrayList<Change>();
    work.each(
        edits.entrySet(),
        () -> {},
        entry -> {
          Point p = entry.getKey();
          BlockData data = entry.getValue();
          String shape = data.getAsString();
          String metadata =
              defaults.computeIfAbsent(shape, ignored -> expectedMetadata(data, null));
          if (labels.containsKey(p)) metadata = expectedMetadata(data, labels.get(p));
          if (standards.contains(p)) metadata = HallMetadata.fingerprint(style.crest(data));
          changes.add(new Change(p, before.get(p), shape, metadata));
        });
    return List.copyOf(changes);
  }

  private static void write(java.io.OutputStream stream, Hall hall, Record record)
      throws IOException {
    try (var out = new DataOutputStream(new GZIPOutputStream(stream))) {
      boolean extended = record.structureVersion() >= 2;
      out.writeInt(record.structureVersion() + 2);
      out.writeUTF(hall.blockRecordIdentity());
      out.writeInt(record.boardVersion());
      if (extended) out.writeInt(record.version());
      writeChanges(out, record.changes());
      if (extended) writeChanges(out, record.expansion());
      if (record.structureVersion() == 3) writeChanges(out, record.fittings());
    }
  }

  private static void writeChanges(DataOutputStream out, List<Change> changes) throws IOException {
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

  /**
   * Publish the complete recovery data before any world mutation, never over a different record.
   */
  static void extend(Path file, Hall hall, Record record) throws IOException {
    if (!record.canResume(hall)) throw new IOException("Invalid expansion record for " + hall.id());
    if (record.version() == 0 && !hall.hasExpansion()) {
      HallJournal.atomicCreate(file, out -> write(out, hall, record));
      return;
    }
    String release = hall.hasExpansion() ? "1.2.1" : "1.2.0";
    Path backup =
        DurableFiles.backup(file, file.resolveSibling(hall.id() + ".dat.gz.pre-" + release));
    var original =
        new Record(
            record.version(),
            record.boardVersion(),
            record.changes(),
            hall.structureVersion(),
            hall.hasExpansion() ? record.expansion() : List.of(),
            List.of());
    if (!read(backup, hall).equals(original)) throw new IOException("Original terrain changed");
    DurableFiles.publish(
        file,
        temp -> {
          try (var output = new java.io.BufferedOutputStream(Files.newOutputStream(temp))) {
            write(output, hall, record);
          }
          if (!read(temp, hall).equals(record) || Files.mismatch(backup, file) != -1)
            throw new IOException(
                "Could not validate the expanded terrain record for " + hall.id());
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
    return undo(
        file,
        world,
        hall,
        partialCreate ? HallJournal.Action.CREATE : HallJournal.Action.REMOVE,
        checkProtection,
        HallWork.INLINE);
  }

  static Result undo(
      Path file,
      World world,
      Hall hall,
      HallJournal.Action action,
      java.util.function.Consumer<org.bukkit.util.BoundingBox> checkProtection,
      HallWork work)
      throws IOException {
    boolean partialCreate = action == HallJournal.Action.CREATE;
    Record record = load(file, hall, partialCreate, work);
    boolean recorded = record.version() != 0;
    if (record.structureVersion() != hall.structureVersion() && !record.canResume(hall))
      throw new IOException("Hall structure and terrain revisions differ for " + hall.id());
    boolean mixed =
        hall.layout() == HallLayout.STONEWATCH
            ? action == HallJournal.Action.REMOVE_DURING_MOVE
            : !partialCreate
                && hall.boardVersion() < hall.layout().boardVersion()
                && work.main(
                    () -> HallBoardUpdate.markers(world, hall).has(HallBoardUpdate.marker(hall)));
    HallBoardUpdate boards =
        mixed || !partialCreate && record.boardVersion() < hall.boardVersion()
            ? work.main(() -> new HallBoardUpdate(hall))
            : null;
    Map<Point, Change> changes = new LinkedHashMap<>();
    for (Change change : record.changes()) changes.put(change.point(), change);
    work.step(
        () -> {
          if (!partialCreate && hall.layout() == HallLayout.STONEWATCH) {
            // The raised stairs cover an old retrofit. On upgraded halls its marker
            // still supplies the original air underneath the later expansion layer.
            var fixtures =
                record.expansion().isEmpty()
                    ? StonewatchInterior.fixtures(hall)
                    : StonewatchInterior.FIXTURES;
            for (HallFixture fixture : fixtures) {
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
    var overlay = new HashMap<Point, Change>();
    for (var layer : List.of(record.expansion(), record.fittings())) {
      for (Change change : layer) {
        Point p = change.point();
        overlay.put(p, change);
        Change base = changes.get(p);
        // Return directly to the earliest terrain, never rebuild the old roof as an intermediate.
        changes.put(
            p,
            new Change(
                p,
                base == null ? change.before() : base.before(),
                change.generated(),
                change.metadata()));
      }
    }
    // The stations were the last layer installed. In particular the removed
    // gallery shelves may themselves cover terrain captured during expansion.
    if (boards != null)
      work.step(
          () -> {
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
              overlay,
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
                  overlay,
                  changes.get(point),
                  skipped)) return;
          var block = HallBuilder.block(world, point);
          // Paper ejects a lectern's book even with physics disabled. Loose books can
          // obstruct a subsequent placement. Only retire a verified guild board.
          if (block.getType() == org.bukkit.Material.LECTERN
              && block.getState() instanceof Lectern lectern) {
            var inventory = lectern.getSnapshotInventory();
            var book = inventory.getItem(0);
            if (book != null && !book.isEmpty()) {
              if (java.util.Arrays.stream(Rank.values())
                  .noneMatch(rank -> HallBuilder.boardBook(hall, rank).equals(book))) {
                skipped[0]++;
                return;
              }
              inventory.setItem(0, null);
              if (!lectern.update(false, false))
                throw new IOException("Could not retire the guild book at " + point);
            }
          }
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
      Map<Point, Change> overlay,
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
    Change addition = overlay.get(change.point());
    boolean matches =
        sameShape(actual, change.generated())
            && matchesMetadata(
                state,
                hall,
                change,
                labels.get(change.point()),
                addition == null ? record.version() : 3,
                partialCreate);
    // Only the interrupted layer can still be showing its captured source. Never
    // mistake a previous expansion's source for a block belonging to the current repair.
    if (!matches
        && addition != null
        && record.canResume(hall)
        && !(state instanceof TileState)
        && (!hall.hasExpansion() || record.fittings().contains(addition)))
      matches = actual.equals(addition.before());
    var board = boards == null ? null : boards.edits.get(change.point());
    if (board != null) {
      matches =
          board.replacement().matches(state, boards.newHall)
              || hall.layout() == HallLayout.FROSTLINE && board.replacement().emptyLectern(state)
              || mixed
                  && (board.previous().matches(state, boards.oldHall)
                      || boards.oldHall.needsBoardMove() && board.previous().emptyLectern(state)
                      || board.intermediate(state));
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
    if (read(file, hall).structureVersion() != hall.structureVersion())
      throw new IOException("Wrong hall structure version in " + file.getFileName());
  }

  static void verifyRetired(Path file, HallJournal journal) throws IOException {
    var hall = journal.hall();
    var saved = read(file, hall);
    // A suspended upgrade may have already published its second layer when the admin
    // switches to removal. The registry still described the old building at that point.
    if (saved.structureVersion() != hall.structureVersion()
        && !(journal.removal() && saved.canResume(hall)))
      throw new IOException("The retiring terrain record does not match " + hall.id());
  }

  static Record load(Path file, Hall hall, boolean required, HallWork work) throws IOException {
    if (!Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
        throw new IOException("Not a regular terrain record for " + hall.id());
      return read(file, hall);
    }
    if (required || hall.requiresOriginalTerrain()) {
      throw new IOException(
          "Missing original terrain for "
              + hall.id()
              + ". Restore "
              + file.getFileName()
              + " from backup before retrying.");
    }
    return work.main(() -> new Record(0, hall.boardVersion(), blueprints(hall)));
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
      boolean extended = version >= 4;
      int structure = extended ? version - 2 : 1;
      int original = extended ? in.readInt() : version;
      if (original < 0 || original > 3 || structure > hall.layout().structureVersion())
        throw new IOException("Invalid original terrain version for " + hall.id());
      var base = readChanges(in, false);
      List<Change> overlay = extended ? readChanges(in, true) : List.of();
      if (extended && original != 3 && overlay.isEmpty())
        throw new IOException("Missing expansion record");
      if (!overlay.isEmpty())
        validateLayer(hall, overlay, HallExpansion.of(hall.layout()).cells, "expansion");
      List<Change> fittings = structure == 3 ? readChanges(in, true) : List.of();
      if (!fittings.isEmpty())
        validateLayer(hall, fittings, HallExpansion.of(hall.layout()).fittings, "fitting");
      if (in.read() != -1) throw new IOException("Trailing data in hall block record");
      return new Record(original, boardVersion, base, structure, overlay, fittings);
    }
  }

  private static void validateLayer(
      Hall hall, List<Change> layer, Map<Point, String> drawing, String description)
      throws IOException {
    var allowed = new java.util.HashSet<Point>();
    for (var local : drawing.keySet()) allowed.add(hall.at(local));
    for (var edit : layer) {
      if (!allowed.contains(edit.point()))
        throw new IOException(
            "Out-of-plan " + description + " at " + edit.point() + " for " + hall.id());
    }
  }

  private static List<Change> readChanges(DataInputStream in, boolean allowEmpty)
      throws IOException {
    int size = in.readInt();
    if (size < (allowEmpty ? 0 : 1) || size > 100_000)
      throw new IOException("The original block record is invalid.");
    List<Change> changes = new ArrayList<>(size);
    var seen = java.util.HashSet.<Point>newHashSet(size);
    for (int i = 0; i < size; i++) {
      var point = new Point(in.readInt(), in.readInt(), in.readInt());
      if (!seen.add(point)) throw new IOException("Duplicate point in hall block record: " + point);
      changes.add(new Change(point, in.readUTF(), in.readUTF(), in.readUTF()));
    }
    return List.copyOf(changes);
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
    if (data.contains("_leaves[") && data.contains("persistent=true"))
      return data.replaceFirst("distance=[0-9]+", "distance=7");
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
