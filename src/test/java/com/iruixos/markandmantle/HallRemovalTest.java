package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HallRemovalTest {
  @TempDir Path folder;
  private static final String DETECTOR = "minecraft:daylight_detector[inverted=false,power=0]";

  @Test
  void undoIgnoresTheSunButKeepsPlayerChanges() {
    for (int power = 0; power <= 15; power++) {
      String lit = "minecraft:daylight_detector[inverted=false,power=" + power + "]";
      assertTrue(HallRemoval.sameShape(lit, DETECTOR));
      assertFalse(HallRemoval.sameShape(lit.replace("false", "true"), DETECTOR));
    }
    assertFalse(
        HallRemoval.sameShape(
            "minecraft:redstone_wire[power=1]", "minecraft:redstone_wire[power=8]"));
    assertFalse(HallRemoval.sameShape("minecraft:air", DETECTOR));
  }

  @Test
  void emptyAndDuplicateCoordinatesDoNotCountAsRecoveryRecords() throws Exception {
    var hall =
        new GuildData.Hall(
            "desert",
            "Desert",
            "savannah",
            UUID.randomUUID(),
            0,
            64,
            0,
            HallBuilder.Facing.SOUTH,
            HallLayout.SUNSPIRE);
    Path record = folder.resolve("desert.dat.gz");
    for (int count = 0; count <= 2; count++) {
      try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(record)))) {
        out.writeInt(3);
        out.writeUTF(hall.blockRecordIdentity());
        out.writeInt(hall.boardVersion());
        out.writeInt(count);
        for (int i = 0; i < count; i++) {
          out.writeInt(0);
          out.writeInt(66);
          out.writeInt(-11);
          out.writeUTF("minecraft:air");
          out.writeUTF(DETECTOR);
          out.writeUTF("default");
        }
      }
      if (count == 1) HallRemoval.verifyRecord(record, hall);
      else assertThrows(IOException.class, () -> HallRemoval.verifyRecord(record, hall));
    }
  }
}
