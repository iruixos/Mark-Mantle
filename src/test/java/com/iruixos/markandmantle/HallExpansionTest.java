package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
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
        layout.boardVersion(),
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
        file, Files.readString(file).replace("structure-version: 2", "structure-version: 3"));
    assertThrows(IllegalArgumentException.class, () -> new GuildData(file, registry.profiles));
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
      var expanded = record.expand(List.of(extra));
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
      assertThrows(IllegalArgumentException.class, () -> expanded.expand(List.of(extra)));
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
        IOException.class, () -> HallRemoval.extend(file, hall, record.expand(List.of(outside))));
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
                    List.of(
                        new HallRemoval.Change(
                            hall.at(new Point(0, -5, 10)),
                            "minecraft:dirt",
                            "minecraft:air",
                            "")))));
    assertArrayEquals(bytes, Files.readAllBytes(file));
  }
}
