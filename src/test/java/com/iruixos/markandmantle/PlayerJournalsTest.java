package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerJournalsTest {
  @TempDir Path directory;
  final UUID owner = UUID.randomUUID();
  final UUID other = UUID.randomUUID();
  final ArrayList<String> issues = new ArrayList<>();

  PlayerJournals open() throws IOException {
    return new PlayerJournals(directory, state -> {}, issues::add);
  }

  Path shard(UUID player) {
    return directory.resolve("guild-progress").resolve(player + ".yml");
  }

  @Test
  void legacyMigrationResumesWithoutReplacingExistingJournals() throws Exception {
    Path legacy = directory.resolve("guild-progress.yml");
    String first = "players:\n  " + owner + ": {rank: B}\n  " + other + ": {rank: INVALID}\n";
    Files.writeString(legacy, first);
    var journals = open();
    assertThrows(PlayerJournals.Unavailable.class, () -> journals.get(owner));
    journals.scan(state -> {});
    assertEquals("B", journals.get(owner).getString("rank"));
    assertThrows(PlayerJournals.Unavailable.class, () -> journals.get(other));
    assertEquals(1, issues.size());
    assertFalse(Files.exists(shard(owner).resolveSibling(".legacy-imported")));
    journals.change(owner, state -> state.set("rank", "A"));
    Files.writeString(legacy, first.replace("INVALID", "C"));
    var retry = open();
    retry.scan(state -> {});
    assertEquals("A", retry.get(owner).getString("rank"));
    assertEquals("C", retry.get(other).getString("rank"));
    assertTrue(Files.isRegularFile(shard(owner).resolveSibling(".legacy-imported")));
    assertFalse(open().importing());
  }

  @Test
  void blankLegacyFileCannotSealAnEmptyImport() throws Exception {
    Path legacy = directory.resolve("guild-progress.yml");
    Files.writeString(legacy, "# interrupted\n");
    var journals = open();
    journals.scan(state -> {});
    assertFalse(Files.exists(shard(owner).resolveSibling(".legacy-imported")));
    assertThrows(
        PlayerJournals.Unavailable.class,
        () -> journals.change(owner, state -> state.set("rank", "D")));
    Files.writeString(legacy, "players:\n  " + owner + ": {rank: A}\n");
    var restored = open();
    restored.scan(state -> {});
    assertEquals("A", restored.get(owner).getString("rank"));
    Files.writeString(shard(other), "");
    assertTrue(
        restored.get(other).getKeys(false).isEmpty(), "a cleared individual override may be empty");
  }

  @Test
  void malformedShardIsIsolatedAndPreserved() throws Exception {
    var journals = open();
    for (String malformed :
        java.util.List.of(
            "rank: C\nrank: B",
            "rank: D\n---\nrank: B",
            "counts: {D: {targets: invalid}}",
            "history: {x: {map: 1.5}}",
            "unlocked: {first: invalid}",
            "reputation: -1")) {
      Files.writeString(shard(owner), malformed);
      assertThrows(PlayerJournals.Unavailable.class, () -> journals.get(owner), malformed);
      assertEquals(malformed, Files.readString(shard(owner)));
    }
    assertEquals(1, issues.size(), "reports only once while a file stays broken");
    journals.change(other, s -> s.set("rank", "C"));
    Files.writeString(shard(owner), "rank: A");
    assertEquals("A", journals.get(owner).getString("rank"));
    assertEquals("C", open().get(other).getString("rank"));
  }

  @Test
  void diskChangesWinOverCachedStateEvenForNewPlayers() throws Exception {
    var journals = open();
    journals.join(owner);
    journals.get(owner);
    Files.writeString(shard(owner), "rank: C");
    assertThrows(IOException.class, () -> journals.change(owner, state -> state.set("rank", "B")));
    assertEquals("C", journals.get(owner).getString("rank"));
    Files.writeString(shard(owner), "rank: A");
    assertThrows(IOException.class, () -> journals.change(owner, state -> state.set("rank", "B")));
    assertEquals("A", journals.get(owner).getString("rank"));
    assertEquals("rank: A", Files.readString(shard(owner)));
    journals.quit(owner);
  }

  @Test
  void asyncChangesPublishOnceInOrderOnTheCallingThread() throws Exception {
    var journals = open();
    var calls = new ArrayList<Thread>();
    var failures = new ArrayList<Exception>();
    try (var writes = new GuildWrites(Logger.getAnonymousLogger())) {
      journals.changeLater(
          owner,
          s -> s.set("reputation", 5),
          writes,
          () -> calls.add(Thread.currentThread()),
          failures::add);
      assertEquals(0, journals.get(owner).getInt("reputation"));
      journals.changeLater(
          owner,
          s -> s.set("reputation", s.getInt("reputation") + 3),
          writes,
          () -> calls.add(Thread.currentThread()),
          failures::add);
      assertEquals(5, journals.get(owner).getInt("reputation"));
      journals.confirm(owner);
      writes.drain();
      assertFalse(writes.hasPending());
      assertEquals(8, open().get(owner).getInt("reputation"));
      assertEquals(java.util.List.of(Thread.currentThread(), Thread.currentThread()), calls);
      assertTrue(failures.isEmpty());
    }
  }
}
