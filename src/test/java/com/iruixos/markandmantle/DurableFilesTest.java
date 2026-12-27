package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DurableFilesTest {
  @TempDir Path folder;

  @Test
  void retryKeepsDistinctBackupsAndReusesIdenticalContents() throws Exception {
    Path source = Files.writeString(folder.resolve("config.yml"), "first");
    Path stem = folder.resolve("config.yml.pre-dev46");
    Path first = DurableFiles.backup(source, stem);
    assertEquals(folder.resolve("config.yml.pre-dev46.bak"), first);
    Files.writeString(source, "second");
    Path second = DurableFiles.backup(source, stem);
    assertEquals(folder.resolve("config.yml.pre-dev46.1.bak"), second);
    assertEquals(second, DurableFiles.backup(source, stem));
    assertEquals("first", Files.readString(first));
    assertEquals("second", Files.readString(second));
    try (var listing = Files.list(folder)) {
      assertEquals(3, listing.count());
    }
  }

  @Test
  void concurrentFirstInstallPreservesTheOtherFile() throws Exception {
    Path file = folder.resolve("contracts.yml");
    assertThrows(
        java.nio.file.FileAlreadyExistsException.class,
        () ->
            DurableFiles.create(
                file,
                temp -> {
                  Files.writeString(temp, "new template");
                  Files.writeString(file, "operator edits");
                }));
    assertEquals("operator edits", Files.readString(file));
    try (var listing = Files.list(folder)) {
      assertEquals(1, listing.count());
    }
  }
}
