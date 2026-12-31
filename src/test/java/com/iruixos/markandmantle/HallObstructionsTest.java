package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.HallObstructions.Entry;
import com.iruixos.markandmantle.HallObstructions.Report;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class HallObstructionsTest {
  private final UUID id = UUID.randomUUID();
  private final Entry visitor =
      new Entry(new Point(-5, 64, 7), "ARMOR_STAND", "LANTERN", "entity", true, "");
  private final Entry chest =
      new Entry(
          new Point(43, 0, -50),
          "CHEST",
          "STONE_BRICKS",
          "container",
          false,
          "minecraft:chest[facing=north]");

  private Report survey(List<Entry> rows) {
    return new Report("harbor", "tideglass", "High Seas", id, Instant.EPOCH, rows);
  }

  @Test
  void listsEveryConflictInOrderWithPermanentObstructionsFirst() {
    var rows = new ArrayList<Entry>();
    rows.add(visitor);
    for (int x = 50; x > 43; x--)
      rows.add(
          new Entry(new Point(x, 3, -2), "GLASS", "AIR", "material", false, "minecraft:glass"));
    rows.add(chest);
    var report = survey(rows);
    rows.clear();
    assertFalse(report.automatic());
    assertEquals(9, report.entries().size());
    assertEquals(2, report.pages());
    assertEquals(chest, report.entries().getFirst());
    assertEquals(44, report.entries().get(1).point().x());
    assertEquals(visitor, report.entries().getLast());
    assertTrue(report.summary().contains("CHEST at (43, 0, -50)"));
    assertTrue(report.summary().contains("/mam guildhall obstructions harbor"));
    assertTrue(survey(List.of(visitor)).automatic());
    assertThrows(IllegalArgumentException.class, () -> survey(List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new Report("../bad", "tideglass", "World", id, Instant.EPOCH, List.of(chest)));
  }

  @Test
  void replacingASurveyCannotLeaveRowsFromAnEarlierScan(@TempDir Path folder) throws Exception {
    var report = survey(List.of(chest, visitor));
    var path = folder.resolve(report.fileName());
    report.save(path);
    var text = Files.readString(path);
    assertTrue(text.contains("World High Seas (" + id + ")"));
    assertTrue(
        text.contains(
            "43\t0\t-50\tCHEST\tSTONE_BRICKS\tcontainer\tReview\tminecraft:chest[facing=north]"));
    assertTrue(text.contains("-5\t64\t7\tARMOR_STAND\tLANTERN\tentity\tTemporary"));
    var update = survey(List.of(visitor));
    update.save(path);
    assertEquals(update.text(), Files.readString(path));
    assertFalse(Files.readString(path).contains("CHEST"));
    try (var files = Files.list(folder)) {
      assertEquals(List.of(path), files.toList());
    }
  }
}
