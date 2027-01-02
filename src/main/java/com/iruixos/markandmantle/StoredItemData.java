package com.iruixos.markandmantle;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;

/** Check the size and shape of a saved Paper item before Paper allocates tag arrays.
 * Paper remains responsible for interpreting and upgrading item components. */
final class StoredItemData {
  static final int MAX_EXPANDED = 2 * 1024 * 1024;
  private static final int MAX_DEPTH = 64;
  private static final int MAX_TAGS = 100_000;
  private final ByteBuffer bytes;
  private int remainingTags = MAX_TAGS;

  private StoredItemData(byte[] bytes) {
    this.bytes = ByteBuffer.wrap(bytes);
  }

  // Paper v1 stores a count and a length for each serialized item. Treat both as untrusted.
  static void checkDeposits(byte[] source) {
    ByteBuffer input = ByteBuffer.wrap(source);
    if (source.length < 5 || source.length > 4 * 1024 * 1024 || input.get() != 1)
      throw new IllegalArgumentException("Invalid recycling deposit record");
    int count = input.getInt();
    if (count < 0 || count > 27) throw new IllegalArgumentException("Invalid recycling deposit count");
    int remaining = 16 * 1024 * 1024;
    for (int i = 0; i < count; i++) {
      if (input.remaining() < 4) throw new IllegalArgumentException("Truncated recycling record");
      int length = input.getInt();
      if (length <= 0 || length > input.remaining())
        throw new IllegalArgumentException("Invalid recycling deposit length");
      try {
        remaining -= check(source, input.position(), length);
        if (remaining < 0) throw new IllegalArgumentException("Recycling deposits too large");
      } catch (IOException error) {
        throw new IllegalArgumentException("Unreadable recycling deposit", error);
      }
      input.position(input.position() + length);
    }
    if (input.hasRemaining()) throw new IllegalArgumentException("Unexpected extra recycling data");
  }

  static int check(byte[] source, int offset, int length) throws IOException {
    if (length <= 0 || length > MAX_EXPANDED) throw new IOException("Invalid stored item length");
    try (var compressed = new GZIPInputStream(new ByteArrayInputStream(source, offset, length))) {
      byte[] raw = compressed.readNBytes(MAX_EXPANDED + 1);
      if (raw.length > MAX_EXPANDED) throw new IOException("Expanded item exceeds storage limit");
      var item = new StoredItemData(raw);
      if (item.bytes.get() != 10) throw new IOException("Expected an item compound");
      item.string();
      item.payload(10, 0);
      if (item.bytes.hasRemaining()) throw new IOException("Trailing item data");
      return raw.length;
    } catch (BufferUnderflowException truncated) {
      throw new IOException("Truncated stored item", truncated);
    }
  }

  private void string() throws IOException {
    skip(Short.toUnsignedInt(bytes.getShort()), 1);
  }

  private void skip(int count, int width) throws IOException {
    if (count < 0 || count > bytes.remaining() / width) throw new IOException("Invalid item field length");
    bytes.position(bytes.position() + count * width);
  }

  // Walk lengths in place. Do not construct any arrays or lists from declared sizes.
  private void payload(int type, int depth) throws IOException {
    if (depth > MAX_DEPTH || --remainingTags < 0) throw new IOException("Stored item too complex");
    switch (type) {
      case 1 -> skip(1, 1);
      case 2 -> skip(1, 2);
      case 3, 5 -> skip(1, 4);
      case 4, 6 -> skip(1, 8);
      case 7 -> skip(bytes.getInt(), 1);
      case 8 -> string();
      case 9 -> {
        int element = bytes.get();
        int count = bytes.getInt();
        if (count < 0 || count > remainingTags || element < 0 || element > 12
            || (element == 0 && count != 0)) throw new IOException("Invalid item list");
        for (int i = 0; i < count; i++) payload(element, depth + 1);
      }
      case 10 -> {
        for (int child; (child = bytes.get()) != 0;) {
          string();
          payload(child, depth + 1);
        }
      }
      case 11 -> skip(bytes.getInt(), 4);
      case 12 -> skip(bytes.getInt(), 8);
      default -> throw new IOException("Invalid item field");
    }
  }
}
