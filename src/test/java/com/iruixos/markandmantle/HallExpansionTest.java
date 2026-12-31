package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import com.iruixos.markandmantle.HallBuilder.Facing;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class HallExpansionTest {
  @TempDir Path folder;
  final UUID world = UUID.randomUUID();

  private Hall old(HallLayout layout, Facing facing) {
    return new Hall(
        "test",
        "The old hall",
        "frontier",
        world,
        -17,
        66,
        -31,
        facing,
        layout,
        layout == HallLayout.STONEWATCH ? 1 : layout.boardVersion(),
        true,
        1);
  }

  @Test
  void onlyTheThreeNewDrawingsChangeTheBuildingVersion() {
    var expected =
        Map.of(
            HallLayout.STONEWATCH,
            "25 × 25 × 21",
            HallLayout.RED_MESA,
            "29 × 26 × 24",
            HallLayout.TIDEGLASS,
            "37 × 30 × 33");
    for (var layout : HallLayout.values()) {
      var drawing = HallExpansion.of(layout);
      assertEquals(expected.containsKey(layout), !drawing.cells.isEmpty());
      for (var facing : Facing.values()) {
        var original = old(layout, facing);
        assertEquals(expected.containsKey(layout), original.needsExpansion());
        if (!original.needsExpansion()) continue;
        var next = original.expanded();
        assertEquals(expected.get(layout), next.extent().dimensions());
        assertFalse(next.needsExpansion());
        assertEquals(next, next.expanded());
        assertEquals(original.blockRecordIdentity(), next.blockRecordIdentity());
        for (var rank : GuildData.Rank.values()) {
          assertEquals(original.lectern(rank), next.lectern(rank));
          assertEquals(original.rankSign(rank), next.rankSign(rank));
        }
        var edits = new HashSet<Point>();
        for (var local : drawing.cells.keySet()) {
          assertTrue(next.extent().contains(local));
          assertTrue(edits.add(next.at(local)));
        }
        for (var rank : GuildData.Rank.values()) {
          assertFalse(edits.contains(next.lectern(rank)));
          assertFalse(edits.contains(next.rankSign(rank)));
        }
        for (var post :
            List.of(layout.trader, layout.receptionist, layout.entranceSign, layout.receptionSign))
          assertFalse(edits.contains(next.at(post)), "service conflict " + post);
        for (int i = 0; i < 3; i++) {
          var r = RecyclingStations.Spot.at(next, i);
          assertFalse(
              edits.contains(r.sign()) || edits.contains(r.chest()) || edits.contains(r.button()));
        }
      }
    }
  }

  @Test
  void approachesRotateAcrossChunksButDoNotBlockBuildingOutside() {
    for (var layout : HallLayout.values()) {
      for (var facing : Facing.values()) {
        var hall = old(layout, facing).expanded();
        var e = hall.extent();
        var buildings = new HallRegions();
        var safe = new HallRegions();
        buildings.add(hall);
        safe.addApproach(hall);
        for (int u : new int[] {e.left(), e.right()}) {
          for (int v : new int[] {e.front(), e.rear()}) {
            var corner = hall.at(new Point(u, e.high(), v));
            assertTrue(buildings.contains(world, corner.x(), corner.y(), corner.z()));
            int edge = u + Integer.signum(u) * 8;
            var p = hall.at(new Point(edge, 0, v));
            var outside = hall.at(new Point(edge + Integer.signum(u), 0, v));
            assertTrue(safe.contains(world, p.x(), p.y(), p.z()));
            assertFalse(safe.contains(UUID.randomUUID(), p.x(), p.y(), p.z()));
            assertFalse(buildings.contains(world, p.x(), p.y(), p.z()));
            assertFalse(safe.contains(world, outside.x(), outside.y(), outside.z()));
          }
        }
        safe.remove(hall);
        assertFalse(safe.contains(world, hall.x(), hall.floor(), hall.z()));
      }
    }
  }

  @Test
  void registryWithoutVersionUpgradesOnceAndKeepsCustomProfile() throws Exception {
    var file = folder.resolve("guild-state.yml");
    var registry = new GuildData(file, Map.of("frontier", Map.of()));
    Hall old = old(HallLayout.TIDEGLASS, Facing.WEST);
    registry.addHall(old);
    String yaml = Files.readString(file);
    assertTrue(yaml.contains("structure-version: 1"));
    Files.writeString(file, yaml.replaceFirst("(?m)^ +structure-version: 1$", ""));
    var bytes = Files.readAllBytes(file);
    var reloaded = new GuildData(file, registry.profiles);
    assertArrayEquals(bytes, Files.readAllBytes(folder.resolve("guild-state.yml.pre-1.2.0.bak")));
    assertArrayEquals(bytes, Files.readAllBytes(file));
    assertEquals(old, reloaded.halls.get(old.id()));
    reloaded.updateHall(old.expanded());
    assertEquals(old.expanded(), new GuildData(file, registry.profiles).halls.get(old.id()));
    assertTrue(Files.notExists(folder.resolve("guild-state.yml.pre-1.2.0.1.bak")));
    Files.writeString(
        file, Files.readString(file).replace("structure-version: 3", "structure-version: 4"));
    assertThrows(IllegalArgumentException.class, () -> new GuildData(file, registry.profiles));
  }

  @Test
  void expansionAndRecoveryUseTheCommittedRegistrationForLecterns() throws Exception {
    for (var layout : List.of(HallLayout.STONEWATCH, HallLayout.TIDEGLASS, HallLayout.RED_MESA)) {
      var file = folder.resolve(layout.id + ".yml");
      var registry = new GuildData(file, Map.of("frontier", Map.of()));
      var old = old(layout, Facing.SOUTH);
      var planned = old.expanded();
      assertThrows(IllegalStateException.class, () -> registry.requireRegisteredHall(planned));
      registry.addHall(old);
      assertThrows(IllegalStateException.class, () -> registry.requireRegisteredHall(planned));

      var committed = old.expanded();
      registry.updateHall(committed);
      assertNotSame(planned, committed);
      assertSame(committed, registry.requireRegisteredHall(planned));

      var recovered = new GuildData(file, registry.profiles);
      assertSame(recovered.halls.get(old.id()), recovered.requireRegisteredHall(planned));
      assertNotSame(committed, recovered.requireRegisteredHall(planned));
      assertThrows(IllegalStateException.class, () -> recovered.requireRegisteredHall(old));
    }
  }

  @Test
  void stonewatchStationsMoveIndependentlyOfExteriorRepairsInEveryDirection() {
    var readers =
        Map.of(
            Rank.D,
            new Point(7, 1, 7),
            Rank.C,
            new Point(7, 1, 13),
            Rank.B,
            new Point(-7, 6, 13),
            Rank.A,
            new Point(8, 6, 4),
            Rank.S,
            new Point(0, 11, 14));
    for (var facing : Facing.values()) {
      var original = old(HallLayout.STONEWATCH, facing);
      assertFalse(original.needsBoardMove());
      assertThrows(IllegalArgumentException.class, () -> original.withBoardVersion(2));
      for (int version : List.of(2, 3)) {
        var built = original.withStructureVersion(version);
        assertTrue(built.needsBoardMove());
        assertTrue(built.needsUpgrade());
        var moved = built.withBoardVersion(2);
        assertEquals(version == 2, moved.needsExpansion());
        assertFalse(moved.needsBoardMove());
        assertFalse(moved.expanded().needsUpgrade());
        assertEquals(built.extent(), moved.extent());
        assertEquals(built.blockRecordIdentity(), moved.blockRecordIdentity());
        assertEquals(built.lectern(Rank.S), moved.lectern(Rank.D));
        assertEquals(built.lectern(Rank.A), moved.lectern(Rank.C));
        var unique = new HashSet<Point>();
        for (var rank : Rank.values()) {
          var book = moved.lectern(rank);
          assertTrue(unique.add(book));
          var f = moved.rankSignFacing(rank);
          assertEquals(
              moved.at(readers.get(rank)),
              new Point(book.x() + f.getModX(), book.y(), book.z() + f.getModZ()));
          assertEquals(
              new Point(book.x() - f.getModX(), book.y() + 1, book.z() - f.getModZ()),
              moved.rankSign(rank));
        }
      }
    }
  }

  @Test
  void unmarkedStonewatchKeepsOriginalBooksUntilTheNewRegistrationIsDurable() throws Exception {
    var file = folder.resolve("guild-state.yml");
    var registry = new GuildData(file, Map.of("frontier", Map.of()));
    var built = old(HallLayout.STONEWATCH, Facing.EAST).expanded();
    registry.addHall(built);
    var yaml = Files.readString(file);
    assertTrue(yaml.contains("board-layout-version: 1"));
    Files.writeString(file, yaml.replaceFirst("(?m)^ +board-layout-version: 1$", ""));
    var bytes = Files.readAllBytes(file);
    var before = new GuildData(file, registry.profiles);
    var backup = folder.resolve("guild-state.yml.pre-1.2.2.bak");
    assertArrayEquals(bytes, Files.readAllBytes(backup));
    assertArrayEquals(bytes, Files.readAllBytes(file));
    assertEquals(built, before.halls.get(built.id()));
    var moved = built.withBoardVersion(2);
    assertThrows(IllegalStateException.class, () -> before.requireRegisteredHall(moved));
    before.updateHall(moved);
    var committed = new GuildData(file, registry.profiles);
    assertEquals(moved, committed.requireRegisteredHall(moved));
    assertThrows(IllegalStateException.class, () -> committed.requireRegisteredHall(built));
    assertArrayEquals(bytes, Files.readAllBytes(backup));
    assertTrue(Files.notExists(folder.resolve("guild-state.yml.pre-1.2.2.1.bak")));
  }

  @Test
  void stationJournalsCanResumeOrRemoveOnlyAnExpandedHallAwaitingTheMove() throws Exception {
    var path = folder.resolve("test.pending");
    var original = old(HallLayout.STONEWATCH, Facing.NORTH);
    var built = original.expanded();
    for (var action :
        List.of(HallJournal.Action.MOVE_BOARDS, HallJournal.Action.REMOVE_DURING_MOVE)) {
      var intent = new HallJournal(built, action);
      intent.publish(path);
      assertEquals(intent, HallJournal.read(path));
      assertEquals(built, intent.footprint());
      assertEquals(action == HallJournal.Action.MOVE_BOARDS, intent.upgrade());
      assertEquals(action == HallJournal.Action.REMOVE_DURING_MOVE, intent.removal());
      for (var invalid :
          List.of(
              original,
              built.withBoardVersion(2),
              old(HallLayout.TIDEGLASS, Facing.NORTH).expanded())) {
        new HallJournal(invalid, action).publish(path);
        assertThrows(IOException.class, () -> HallJournal.read(path));
      }
    }
  }

  @Test
  void readsOldJournalAndPersistsTheRecoverableUpgradeIntent() throws Exception {
    Hall old = old(HallLayout.STONEWATCH, Facing.NORTH);
    var path = folder.resolve("test.pending");
    try (var out = new DataOutputStream(Files.newOutputStream(path))) {
      out.writeInt(3);
      out.writeUTF("CREATE");
      out.writeUTF(old.id());
      out.writeUTF(old.name());
      out.writeUTF(old.profile());
      out.writeUTF(old.world().toString());
      out.writeInt(old.x());
      out.writeInt(old.floor());
      out.writeInt(old.z());
      out.writeUTF(old.facing().name());
      out.writeUTF(old.layout().name());
      out.writeInt(old.boardVersion());
      out.writeBoolean(true);
    }
    assertEquals(new HallJournal(old, HallJournal.Action.CREATE), HallJournal.read(path));
    var upgrade = new HallJournal(old, HallJournal.Action.UPGRADE);
    upgrade.publish(path);
    assertEquals(upgrade, HallJournal.read(path));
    assertEquals(old.expanded(), HallJournal.read(path).footprint());
    new HallJournal(old.expanded(), HallJournal.Action.UPGRADE).publish(path);
    assertThrows(IOException.class, () -> HallJournal.read(path));
  }

  private void writeOld(Path file, Hall hall, int version, String before) throws IOException {
    try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
      out.writeInt(version);
      out.writeUTF(hall.blockRecordIdentity());
      if (version >= 3) out.writeInt(hall.boardVersion());
      out.writeInt(1);
      out.writeInt(hall.x());
      out.writeInt(hall.floor());
      out.writeInt(hall.z());
      out.writeUTF(before);
      out.writeUTF("minecraft:stone_bricks");
      out.writeUTF("");
    }
  }

  @Test
  void extendingPreExistingRecordsKeepsTheOriginalBytesAndAnIndependentSecondLayer()
      throws Exception {
    var old = old(HallLayout.RED_MESA, Facing.EAST);
    var next = old.expanded();
    var extra =
        new HallRemoval.Change(
            old.at(new Point(0, -6, 14)), "minecraft:gold_ore", "minecraft:cut_red_sandstone", "");
    for (int version : List.of(1, 2, 3)) {
      var dir = Files.createDirectory(folder.resolve("v" + version));
      var file = dir.resolve("test.dat.gz");
      writeOld(file, old, version, "minecraft:granite");
      byte[] bytes = Files.readAllBytes(file);
      var record = HallRemoval.load(file, old, false, HallWork.INLINE);
      assertEquals(version, record.version());
      var expanded = record.expand(2, List.of(extra));
      HallRemoval.extend(file, old, expanded);
      assertArrayEquals(bytes, Files.readAllBytes(dir.resolve("test.dat.gz.pre-1.2.0.bak")));
      assertEquals(expanded, HallRemoval.load(file, next, false, HallWork.INLINE));
      HallRemoval.verifyRecord(file, next);
      HallRemoval.verifyRetired(file, new HallJournal(old, HallJournal.Action.REMOVE));
      assertThrows(
          IOException.class,
          () ->
              HallRemoval.verifyRetired(
                  file, new HallJournal(old, HallJournal.Action.DISCARD_UNREGISTERED)));
      assertThrows(IOException.class, () -> HallRemoval.verifyRecord(file, old));
      assertThrows(IllegalArgumentException.class, () -> expanded.expand(2, List.of(extra)));
    }
  }

  @Test
  void refusesExpansionOutsideTheApprovedDrawingBeforeReplacingOriginals() throws Exception {
    var hall = old(HallLayout.TIDEGLASS, Facing.WEST);
    var file = folder.resolve("test.dat.gz");
    writeOld(file, hall, 3, "minecraft:clay");
    byte[] before = Files.readAllBytes(file);
    var record = HallRemoval.load(file, hall, false, HallWork.INLINE);
    var outside =
        new HallRemoval.Change(
            hall.at(new Point(-20, 0, 12)), "minecraft:water", "minecraft:oak_log", "");
    assertThrows(
        IOException.class,
        () -> HallRemoval.extend(file, hall, record.expand(2, List.of(outside))));
    assertArrayEquals(before, Files.readAllBytes(file));
  }

  @Test
  void refusesMissingMismatchedAndConcurrentlyReplacedOriginals() throws Exception {
    var hall = old(HallLayout.RED_MESA, Facing.SOUTH);
    var file = folder.resolve("test.dat.gz");
    assertThrows(IOException.class, () -> HallRemoval.load(file, hall, false, HallWork.INLINE));
    writeOld(file, hall, 3, "minecraft:stone");
    assertThrows(
        IOException.class,
        () ->
            HallRemoval.load(
                file, old(HallLayout.STONEWATCH, Facing.SOUTH), false, HallWork.INLINE));
    var record = HallRemoval.load(file, hall, false, HallWork.INLINE);
    writeOld(file, hall, 3, "minecraft:dirt");
    var bytes = Files.readAllBytes(file);
    assertThrows(
        IOException.class,
        () ->
            HallRemoval.extend(
                file,
                hall,
                record.expand(
                    2,
                    List.of(
                        new HallRemoval.Change(
                            hall.at(new Point(0, -5, 10)),
                            "minecraft:dirt",
                            "minecraft:air",
                            "")))));
    assertArrayEquals(bytes, Files.readAllBytes(file));
  }

  @Test
  void fittingsOnlyChangeTheTwoExpandedPlansAndLeaveWorkstationsAlone() {
    for (var layout : HallLayout.values()) {
      var drawing = HallExpansion.of(layout);
      if (layout != HallLayout.STONEWATCH && layout != HallLayout.TIDEGLASS) {
        assertTrue(drawing.fittings.isEmpty());
        continue;
      }
      assertEquals(3, layout.structureVersion());
      assertEquals(drawing.previousFittings.keySet(), drawing.fittings.keySet());
      for (var p : drawing.fittings.keySet()) {
        var previous = drawing.previousFittings.get(p);
        var next = drawing.fittings.get(p);
        assertEquals(next, drawing.cells.get(p));
        assertNotEquals(previous, next);
        assertTrue(
            previous.equals("air")
                || previous.startsWith("dark_oak_fence[")
                || previous.startsWith("spruce_stairs[")
                || previous.contains("_trapdoor["));
        if (previous.contains("_trapdoor[")) {
          assertEquals(previous.replace("half=top", "facing=south,half=top"), next);
        }
      }
      for (var facing : Facing.values()) {
        Hall v2 = old(layout, facing).withStructureVersion(2);
        assertTrue(v2.needsExpansion());
        assertTrue(v2.hasExpansion());
        assertEquals(layout.extent(), v2.extent());
        assertEquals(v2.extent(), v2.expanded().extent());
        assertEquals(v2.blockRecordIdentity(), v2.expanded().blockRecordIdentity());
        assertEquals(v2.expanded(), new HallJournal(v2, HallJournal.Action.UPGRADE).footprint());
        var protectedArea = new HallRegions();
        protectedArea.add(v2);
        var outer =
            v2.at(
                new Point(layout.extent().left(), layout.extent().high(), layout.extent().rear()));
        assertTrue(protectedArea.contains(world, outer.x(), outer.y(), outer.z()));
      }
    }
    var a = HallExpansion.of(HallLayout.STONEWATCH);
    assertEquals("air", a.cells.get(new Point(-8, 6, 11)));
    assertFalse(a.fittings.containsKey(new Point(-9, 6, 11)));
    for (var p :
        List.of(
            new Point(-7, 6, 5),
            new Point(-4, 6, 4),
            new Point(4, 6, 4),
            new Point(4, 6, 14),
            new Point(3, 6, 5))) {
      assertEquals("air", a.previousFittings.get(p));
      assertTrue(a.fittings.get(p).startsWith("dark_oak_fence["));
    }
    var b = HallExpansion.of(HallLayout.TIDEGLASS);
    for (int u = -1; u <= 1; u++) assertEquals("air", b.cells.get(new Point(u, 7, 18)));
    assertEquals("spruce_stairs[facing=west,half=bottom]", b.cells.get(new Point(-2, 7, 18)));
    assertEquals("spruce_stairs[facing=east,half=bottom]", b.cells.get(new Point(2, 7, 18)));
    for (int u : new int[] {-3, 3}) assertFalse(b.fittings.containsKey(new Point(u, 7, 18)));
  }

  @Test
  void existingExpandedRegistryGetsItsOwnBackupAndRemainsReadable() throws Exception {
    var file = folder.resolve("guild-state.yml");
    var registry = new GuildData(file, Map.of("frontier", Map.of()));
    var v2 = old(HallLayout.STONEWATCH, Facing.NORTH).withStructureVersion(2);
    registry.addHall(v2);
    var original = Files.readAllBytes(file);
    var reload = new GuildData(file, registry.profiles);
    assertArrayEquals(
        original, Files.readAllBytes(folder.resolve("guild-state.yml.pre-1.2.1.bak")));
    assertArrayEquals(original, Files.readAllBytes(file));
    assertEquals(v2, reload.halls.get(v2.id()));
    new GuildData(file, registry.profiles);
    assertFalse(Files.exists(folder.resolve("guild-state.yml.pre-1.2.1.1.bak")));
    var pending = folder.resolve("test.pending");
    var intent = new HallJournal(v2, HallJournal.Action.UPGRADE);
    intent.write(pending);
    assertEquals(intent, HallJournal.read(pending));
    reload.updateHall(v2.expanded());
    assertEquals(v2.expanded(), new GuildData(file, reload.profiles).halls.get(v2.id()));
    assertArrayEquals(
        original, Files.readAllBytes(folder.resolve("guild-state.yml.pre-1.2.1.bak")));
  }

  @Test
  void interruptedRepairsKeepAllTerrainLayersAndTheEarlierExpansionTarget() throws Exception {
    var hall = old(HallLayout.STONEWATCH, Facing.WEST);
    var v2 = hall.withStructureVersion(2);
    var next = hall.expanded();
    var file = folder.resolve("test.dat.gz");
    writeOld(file, hall, 3, "minecraft:andesite");
    byte[] initial = Files.readAllBytes(file);
    var base = HallRemoval.load(file, hall, false, HallWork.INLINE);
    var seat = hall.at(new Point(-8, 6, 11));
    var originalSeat =
        new HallRemoval.Change(
            seat, "minecraft:stone", "minecraft:spruce_stairs[facing=south,half=bottom]", "");
    var expansion = base.expand(2, List.of(originalSeat));
    HallRemoval.extend(file, hall, expansion);
    var expandedBytes = Files.readAllBytes(file);
    assertEquals(next, HallUpgrade.target(hall, base));
    assertEquals(v2, HallUpgrade.target(hall, expansion));
    assertEquals(next, HallUpgrade.target(v2, expansion));
    var gap = new HallRemoval.Change(seat, originalSeat.generated(), "minecraft:air", "");
    var repaired = expansion.expand(3, List.of(gap));
    HallRemoval.extend(file, v2, repaired);
    assertEquals(next, HallUpgrade.target(v2, repaired));
    assertThrows(IOException.class, () -> HallUpgrade.target(hall, repaired));
    assertEquals(repaired, HallRemoval.load(file, next, false, HallWork.INLINE));
    assertEquals(base.changes(), repaired.changes());
    assertEquals(expansion.expansion(), repaired.expansion());
    assertEquals(List.of(gap), repaired.fittings());
    HallRemoval.verifyRetired(file, new HallJournal(v2, HallJournal.Action.REMOVE));
    assertThrows(IOException.class, () -> HallRemoval.verifyRecord(file, v2));
    assertThrows(
        IOException.class,
        () -> HallRemoval.verifyRetired(file, new HallJournal(hall, HallJournal.Action.REMOVE)));
    assertArrayEquals(initial, Files.readAllBytes(folder.resolve("test.dat.gz.pre-1.2.0.bak")));
    assertArrayEquals(
        expandedBytes, Files.readAllBytes(folder.resolve("test.dat.gz.pre-1.2.1.bak")));
  }

  @Test
  void fittingsCannotClaimAnAdjacentBarrelEvenInsideTheOriginalDrawing() throws Exception {
    var hall = old(HallLayout.TIDEGLASS, Facing.SOUTH);
    var file = folder.resolve("test.dat.gz");
    writeOld(file, hall, 3, "minecraft:clay");
    var base = HallRemoval.load(file, hall, false, HallWork.INLINE);
    var point = hall.at(new Point(-3, 7, 18));
    var expansion =
        base.expand(
            2, List.of(new HallRemoval.Change(point, "minecraft:air", "minecraft:barrel", "")));
    HallRemoval.extend(file, hall, expansion);
    var v2 = hall.withStructureVersion(2);
    var before = Files.readAllBytes(file);
    var invalid =
        expansion.expand(
            3, List.of(new HallRemoval.Change(point, "minecraft:barrel", "minecraft:air", "")));
    assertThrows(IOException.class, () -> HallRemoval.extend(file, v2, invalid));
    assertArrayEquals(before, Files.readAllBytes(file));
    HallRemoval.extend(file, v2, expansion.expand(3, List.of()));
    HallRemoval.verifyRecord(file, hall.expanded());
  }
}
