package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GuildDataTest {
  @TempDir Path directory;
  final UUID leader = UUID.randomUUID();
  final UUID guest = UUID.randomUUID();
  final UUID other = UUID.randomUUID();

  GuildData registry() throws Exception {
    return new GuildData(directory.resolve("registry.yml"), Map.of("frontier", Map.of()));
  }

  @Test
  void rosterChangesAreVisibleOnlyAfterCommitAndSurviveReload() throws Exception {
    GuildData data = registry();
    try (var writer = new GuildWrites(Logger.getAnonymousLogger())) {
      data.backgroundWrites(writer);
      var failures = new ArrayList<Exception>();
      var views = new ArrayList<UUID>();
      data.submit(
          d -> d.setParty(leader, Set.of(leader, guest)),
          () -> views.add(data.leaderOf(guest)),
          failures::add);
      data.pumpWrites();
      assertEquals(guest, data.leaderOf(guest));
      data.flushWrites();
      assertEquals(Set.of(guest, leader), data.roster(guest));
      assertEquals(leader, registry().leaderOf(guest));
      assertEquals(java.util.List.of(leader), views);
      assertTrue(failures.isEmpty());
      assertThrows(
          IllegalArgumentException.class, () -> data.setParty(other, Set.of(other, guest)));
      assertThrows(
          IllegalArgumentException.class, () -> data.setParty(other, Set.of(other, leader)));
      data.setParty(leader, Set.of(leader, other));
      assertEquals(Set.of(guest), data.roster(guest));
      assertEquals(leader, data.leaderOf(other));
      data.setParty(leader, Set.of());
      assertEquals(other, data.leaderOf(other));
      assertEquals(Set.of(leader), registry().roster(leader));
    }
  }

  @Test
  void failedPartySaveRestoresBothViews() throws Exception {
    GuildData data = registry();
    data.setParty(leader, Set.of(leader, guest));
    Path file = directory.resolve("registry.yml");
    Files.move(file, directory.resolve("first.yml"));
    Files.createDirectory(file);
    assertThrows(IOException.class, () -> data.setParty(leader, Set.of(leader, other)));
    assertEquals(leader, data.leaderOf(guest));
    assertEquals(other, data.leaderOf(other));
    assertEquals(Set.of(leader, guest), data.roster(leader));
  }

  @Test
  void failureHandlerCanIssueWritesWithoutAnOlderSnapshotOverwritingThem() throws Exception {
    GuildData data = registry();
    UUID second = UUID.randomUUID();
    var errors = new ArrayList<Exception>();
    try (var writer = new GuildWrites(Logger.getAnonymousLogger())) {
      data.backgroundWrites(writer);
      data.submit(d -> d.setParty(leader, Set.of(leader, guest)), () -> {}, errors::add);
      data.submit(
          d -> {
            throw new IOException("deliberate failure");
          },
          () -> fail("committed invalid change"),
          failure -> {
            errors.add(failure);
            try {
              data.setParty(other, Set.of(other, second));
            } catch (IOException unexpected) {
              errors.add(unexpected);
            }
          });
      data.flushWrites();
      assertEquals(1, errors.size());
      assertEquals("deliberate failure", errors.getFirst().getMessage());
      assertEquals(leader, data.leaderOf(guest));
      assertEquals(other, data.leaderOf(second));
      assertEquals(other, registry().leaderOf(second));
    }
  }

  @Test
  void registryRejectsDuplicateAndMissingHallsInsteadOfLosingTerrainIdentity() throws Exception {
    var data = registry();
    var first =
        new GuildData.Hall(
            "north",
            "North",
            "frontier",
            leader,
            0,
            72,
            0,
            HallBuilder.Facing.NORTH,
            HallLayout.STONEWATCH);
    var duplicate =
        new GuildData.Hall(
            "north",
            "Other",
            "frontier",
            leader,
            20,
            77,
            0,
            HallBuilder.Facing.NORTH,
            HallLayout.STONEWATCH);
    assertThrows(IllegalArgumentException.class, () -> data.updateHall(first));
    data.addHall(first);
    assertThrows(IllegalArgumentException.class, () -> data.addHall(duplicate));
    assertThrows(IllegalArgumentException.class, () -> data.unregisterHall(duplicate));
    assertEquals(first, registry().halls.get("north"));
  }
}
