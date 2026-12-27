package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** A transfer may advance only after both the contents and the published filename are durable. */
final class DurableFiles {
  private DurableFiles() {}

  // A rename followed by a failed directory flush has an indeterminate outcome.
  // Reopen the stores before using their in-memory reservations again.
  private static volatile IOException uncertainPublish;

  static void checkWritable() throws IOException {
    if (uncertainPublish != null)
      throw new IOException("Reload the guild stores after a failed publication", uncertainPublish);
  }

  static Path directory(Path path) throws IOException {
    path = path.toAbsolutePath().normalize();
    Path parent = path.getParent();
    if (parent != null && Files.notExists(parent)) directory(parent);
    Files.createDirectories(path);
    if (parent != null) syncDirectory(parent);
    syncDirectory(path);
    return path;
  }

  static void syncFile(Path path) throws IOException {
    try (var channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
      channel.force(true);
    }
  }

  static void syncDirectory(Path path) throws IOException {
    try (var channel = FileChannel.open(path, StandardOpenOption.READ)) {
      channel.force(true);
    } catch (IOException | UnsupportedOperationException failure) {
      throw new IOException(
          "Could not sync directory "
              + path
              + ". Check permissions and use server storage that supports directory syncing.",
          failure);
    }
  }

  interface Writer {
    void write(Path temp) throws IOException;
  }

  /** Prepare detached contents on the writer thread. No authoritative name changes here. */
  static Path prepare(Path destination, Writer writer) throws IOException {
    checkWritable();
    Path temp = Files.createTempFile(destination.toAbsolutePath().getParent(), ".guild-", ".tmp");
    try {
      writer.write(temp);
      syncFile(temp);
      return temp;
    } catch (IOException | RuntimeException failure) {
      Files.deleteIfExists(temp);
      throw failure;
    }
  }

  /** Publish the already synced file after the server has revalidated its terrain snapshot. */
  static void commitPrepared(Path temp, Path destination) throws IOException {
    checkWritable();
    Path parent = destination.toAbsolutePath().getParent();
    try (var directory = FileChannel.open(parent, StandardOpenOption.READ)) {
      Files.move(
          temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      try {
        directory.force(true);
      } catch (IOException | RuntimeException failure) {
        uncertainPublish =
            new IOException("Could not confirm publication of " + destination, failure);
        throw uncertainPublish;
      }
    }
  }

  static void publish(Path destination, Writer writer) throws IOException {
    publish(destination, writer, true);
  }

  /** Create only if absent. Atomic rename on POSIX can replace a competing destination. */
  static void create(Path destination, Writer writer) throws IOException {
    publish(destination, writer, false);
  }

  private static void publish(Path destination, Writer writer, boolean replace) throws IOException {
    checkWritable();
    Path parent = destination.toAbsolutePath().getParent();
    Path temp = Files.createTempFile(parent, ".guild-", ".tmp");
    boolean published = false;
    try (var directory = FileChannel.open(parent, StandardOpenOption.READ)) {
      writer.write(temp);
      syncFile(temp);
      if (replace)
        Files.move(
            temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      else {
        try {
          Files.createLink(destination, temp);
        } catch (UnsupportedOperationException failure) {
          throw new IOException(
              "Filesystem cannot publish a new journal without replacing an existing file",
              failure);
        }
      }
      published = true;
      if (!replace) Files.delete(temp);
      directory.force(true);
    } catch (IOException | RuntimeException failure) {
      if (!published) throw failure;
      uncertainPublish =
          new IOException("Could not confirm publication of " + destination, failure);
      throw uncertainPublish;
    } finally {
      if (!published) Files.deleteIfExists(temp);
    }
  }

  /** Keep the exact input to each migration, reusing an identical backup after a retry. */
  static Path backup(Path source, Path stem) throws IOException {
    if (!Files.isRegularFile(source))
      throw new IOException("Expected a settings file at " + source);
    for (int suffix = 0; ; suffix++) {
      Path copy =
          stem.resolveSibling(stem.getFileName() + (suffix == 0 ? "" : "." + suffix) + ".bak");
      if (Files.notExists(copy, LinkOption.NOFOLLOW_LINKS)) {
        try {
          create(copy, temp -> Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING));
          return copy;
        } catch (FileAlreadyExistsException createdConcurrently) {
          // Reuse an identical backup or preserve the other version as well.
        }
      }
      if (Files.isRegularFile(copy, LinkOption.NOFOLLOW_LINKS)
          && Files.mismatch(source, copy) == -1) return copy;
      if (!Files.exists(copy, LinkOption.NOFOLLOW_LINKS))
        throw new IOException("Cannot access backup " + copy);
    }
  }

  static void retire(Path file) throws IOException {
    checkWritable();
    Files.deleteIfExists(file);
    // Retrying after an interrupted flush must also work when the name is already gone.
    syncDirectory(file.toAbsolutePath().getParent());
  }
}
