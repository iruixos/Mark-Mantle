package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import java.io.*;
import java.nio.file.*;
import java.util.UUID;

/**
 * The guild registry is the commit point. Keep the intent until both stores have reached that
 * point.
 */
record HallJournal(Hall hall, Action action) {
  enum Action {
    CREATE,
    REMOVE,
    DISCARD_UNREGISTERED,
    UPGRADE,
    MOVE_BOARDS,
    REMOVE_DURING_MOVE
  }

  private static final int VERSION = 5;

  boolean upgrade() {
    return action == Action.UPGRADE || action == Action.MOVE_BOARDS;
  }

  boolean removal() {
    return action == Action.REMOVE || action == Action.REMOVE_DURING_MOVE;
  }

  Hall footprint() {
    return hall.needsExpansion() && (action == Action.UPGRADE || action == Action.REMOVE)
        ? hall.expanded()
        : hall;
  }

  static HallJournal read(Path file) throws IOException {
    try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
      int version = in.readInt();
      if (version < 1 || version > VERSION)
        throw new IOException("Unknown hall transaction version");
      Action action = Action.valueOf(in.readUTF());
      if (version < 3 && action == Action.DISCARD_UNREGISTERED)
        throw new IOException("Invalid hall transaction phase");
      String id = in.readUTF();
      if (!Hall.validId(id) || !file.getFileName().toString().equals(id + ".pending")) {
        throw new IOException("Invalid transaction ID");
      }
      Hall hall =
          new Hall(
              id,
              in.readUTF(),
              in.readUTF(),
              UUID.fromString(in.readUTF()),
              in.readInt(),
              in.readInt(),
              in.readInt(),
              HallBuilder.Facing.valueOf(in.readUTF()),
              HallLayout.valueOf(in.readUTF()),
              version == 1 ? 1 : in.readInt(),
              version < 3 || in.readBoolean(),
              version < 4 ? 1 : in.readInt());
      if (action == Action.UPGRADE && (version < 4 || !hall.needsExpansion()))
        throw new IOException("Invalid hall upgrade intent");
      if ((action == Action.MOVE_BOARDS || action == Action.REMOVE_DURING_MOVE)
          && (version < 5 || !hall.needsBoardMove()))
        throw new IOException("Invalid Stonewatch station transaction");
      if (version == 1 && !in.readBoolean() && hall.layout() == HallLayout.FROSTLINE)
        hall = hall.withBoardVersion(2);
      if (in.read() != -1) throw new IOException("Trailing hall transaction data");
      return new HallJournal(hall, action);
    }
  }

  void write(Path file) throws IOException {
    try {
      atomicCreate(file, this::writeTo);
    } catch (FileAlreadyExistsException conflict) {
      throw new IOException(
          "An unfinished hall operation already exists for " + hall.id(), conflict);
    }
  }

  /** Replace a durable intent after the previous phase is safe to finish or discard. */
  void publish(Path file) throws IOException {
    DurableFiles.publish(file, buffered(this::writeTo));
  }

  private void writeTo(OutputStream output) throws IOException {
    DataOutputStream out = new DataOutputStream(output);
    out.writeInt(VERSION);
    out.writeUTF(action.name());
    out.writeUTF(hall.id());
    out.writeUTF(hall.name());
    out.writeUTF(hall.profile());
    out.writeUTF(hall.world().toString());
    out.writeInt(hall.x());
    out.writeInt(hall.floor());
    out.writeInt(hall.z());
    out.writeUTF(hall.facing().name());
    out.writeUTF(hall.layout().name());
    out.writeInt(hall.boardVersion());
    out.writeBoolean(hall.requiresOriginalTerrain());
    out.writeInt(hall.structureVersion());
  }

  interface Writer {
    void write(OutputStream out) throws IOException;
  }

  static void atomicCreate(Path file, Writer writer) throws IOException {
    if (Files.notExists(file.toAbsolutePath().getParent()))
      DurableFiles.directory(file.toAbsolutePath().getParent());
    DurableFiles.create(file, buffered(writer));
  }

  private static DurableFiles.Writer buffered(Writer writer) {
    return temp -> {
      try (var out = new BufferedOutputStream(Files.newOutputStream(temp))) {
        writer.write(out);
      }
    };
  }
}
