package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

record StructureRecord(
    UUID world,
    Point spawn,
    Map<Point, String> before,
    Map<Point, String> generated,
    long expires,
    int growthStage,
    long nextGrowth,
    Set<Point> playerEdits,
    boolean issued,
    Map<Point, Set<String>> previous,
    Map<Point, Map<Integer, Stock>> stock,
    long restoringSince) {
  record Stock(Material type, int count) {}

  StructureRecord edited(Set<Point> edits) {
    return new StructureRecord(
        world,
        spawn,
        before,
        generated,
        expires,
        growthStage,
        nextGrowth,
        Set.copyOf(edits),
        issued,
        previous,
        stock,
        restoringSince);
  }

  StructureRecord status(boolean issued, long epoch) {
    return new StructureRecord(
        world,
        spawn,
        before,
        generated,
        expires,
        growthStage,
        nextGrowth,
        playerEdits,
        issued,
        previous,
        stock,
        epoch);
  }

  StructureRecord transition(
      Map<Point, String> terrain, Map<Point, String> intended, long expiry, int stage, long next) {
    Map<Point, Set<String>> history = new LinkedHashMap<>(previous);
    intended.forEach(
        (point, target) -> {
          String source = generated.getOrDefault(point, terrain.get(point));
          if (!target.equals(source)) {
            var states = new HashSet<>(history.getOrDefault(point, Set.of()));
            states.add(source);
            history.put(point, Set.copyOf(states));
          }
        });
    return new StructureRecord(
        world,
        spawn,
        terrain,
        intended,
        expiry,
        stage,
        next,
        playerEdits,
        issued,
        history,
        stock,
        restoringSince);
  }

  boolean recognises(Point point, String current) {
    return current.equals(before.get(point))
        || current.equals(generated.get(point))
        || previous.getOrDefault(point, Set.of()).contains(current);
  }

  static UUID uuid(String value, String field) {
    try {
      UUID id = UUID.fromString(value);
      if (id.toString().equalsIgnoreCase(value)) return id;
    } catch (IllegalArgumentException | NullPointerException ignored) {
    }
    throw new IllegalArgumentException(field + " requires a canonical UUID");
  }

  private static long number(YamlConfiguration yaml, String key, long min, long max) {
    Object o = yaml.get(key);
    if (!(o instanceof Integer || o instanceof Long)
        || ((Number) o).longValue() < min
        || ((Number) o).longValue() > max)
      throw new IllegalArgumentException(key + " requires an integer in " + min + ".." + max);
    return ((Number) o).longValue();
  }

  private static List<?> list(YamlConfiguration yaml, String key, boolean required) {
    if (!required && !yaml.contains(key)) return List.of();
    if (yaml.get(key) instanceof List<?> entries && (!required || !entries.isEmpty()))
      return entries;
    throw new IllegalArgumentException(
        key + " requires a list" + (required ? " of recorded blocks" : ""));
  }

  private static String[] fields(Object row, int size, String field) {
    if (row instanceof String line) {
      String[] parts = line.split("\\|", -1);
      if (parts.length == size) return parts;
    }
    throw new IllegalArgumentException(field + " requires " + size + " fields");
  }

  private static Point position(String[] row, Point spawn) {
    Point p = new Point(coordinate(row[0], "x"), coordinate(row[1], "y"), coordinate(row[2], "z"));
    if (Math.abs((long) p.x() - spawn.x()) > 64
        || Math.abs((long) p.z() - spawn.z()) > 64
        || Math.abs((long) p.y() - spawn.y()) > 512)
      throw new IllegalArgumentException("point outside structure footprint");
    return p;
  }

  private static int coordinate(String value, String axis) {
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException failure) {
      throw new IllegalArgumentException("invalid " + axis + " coordinate", failure);
    }
  }

  private static void validateState(String value, Consumer<String> validate, String field) {
    try {
      if (value.isBlank()) throw new IllegalArgumentException("empty block data");
      validate.accept(value);
    } catch (RuntimeException failure) {
      throw new IllegalArgumentException(field + " block data: " + value, failure);
    }
  }

  static StructureRecord read(YamlConfiguration yaml, Consumer<String> validate) {
    UUID world = uuid(yaml.getString("world"), "world");
    Point spawn =
        new Point(
            (int) number(yaml, "x", -30000000, 30000000),
            (int) number(yaml, "y", -30000000, 30000000),
            (int) number(yaml, "z", -30000000, 30000000));
    boolean modern = yaml.contains("format");
    if (modern) number(yaml, "format", 1, 1);
    else if (yaml.contains("issued")
        || yaml.contains("restoring-since")
        || yaml.contains("previous")
        || yaml.contains("stock"))
      throw new IllegalArgumentException("format missing from versioned structure record");
    long expires = number(yaml, "expires", -2, Long.MAX_VALUE);
    int stage =
        modern || yaml.contains("growth-stage") ? (int) number(yaml, "growth-stage", 0, 3) : 0;
    long next =
        modern || yaml.contains("next-growth") ? number(yaml, "next-growth", 0, Long.MAX_VALUE) : 0;
    boolean issued = expires != -2;
    if (modern) {
      if (!yaml.isBoolean("issued"))
        throw new IllegalArgumentException("issued requires a boolean");
      issued = yaml.getBoolean("issued");
    }
    long restoring = modern ? number(yaml, "restoring-since", 0, Long.MAX_VALUE) : 0;
    Map<Point, String> before = new LinkedHashMap<>(), generated = new LinkedHashMap<>();
    Map<Point, Set<String>> previous = new LinkedHashMap<>();
    Map<Point, Map<Integer, Stock>> stock = new LinkedHashMap<>();
    Set<Point> edits = new HashSet<>();
    for (String key : List.of("blocks", "previous", "stock", "player-edits")) {
      if (modern && !(yaml.get(key) instanceof List<?>))
        throw new IllegalArgumentException(key + " requires a list");
      int index = 0;
      for (Object entry : list(yaml, key, key.equals("blocks"))) {
        String field = key + "[" + index++ + "]";
        try {
          var parts =
              fields(
                  entry,
                  switch (key) {
                    case "blocks" -> 5;
                    case "previous" -> 4;
                    case "stock" -> 6;
                    default -> 3;
                  },
                  field);
          Point p = position(parts, spawn);
          switch (key) {
            case "blocks" -> {
              validateState(parts[3], validate, "original");
              validateState(parts[4], validate, "generated");
              if (before.put(p, parts[3]) != null)
                throw new IllegalArgumentException("duplicate block");
              generated.put(p, parts[4]);
            }
            case "previous" -> {
              if (!before.containsKey(p))
                throw new IllegalArgumentException("unknown transition point");
              validateState(parts[3], validate, "previous");
              previous.computeIfAbsent(p, k -> new HashSet<>()).add(parts[3]);
            }
            case "stock" -> {
              if (!generated.getOrDefault(p, "").matches("minecraft:barrel(\\[.*])?"))
                throw new IllegalArgumentException("stock requires a generated barrel");
              int slot = Integer.parseInt(parts[3]), count = Integer.parseInt(parts[5]);
              Material type = Material.valueOf(parts[4]);
              if (slot < 0
                  || slot >= 27
                  || !type.isItem()
                  || type.isAir()
                  || count < 1
                  || count > type.getMaxStackSize())
                throw new IllegalArgumentException("invalid stock item or slot");
              if (stock.computeIfAbsent(p, k -> new HashMap<>()).put(slot, new Stock(type, count))
                  != null) throw new IllegalArgumentException("duplicate stock slot");
            }
            case "player-edits" -> edits.add(p);
          }
        } catch (RuntimeException failure) {
          throw new IllegalArgumentException(field + ": " + failure.getMessage(), failure);
        }
      }
    }
    return new StructureRecord(
        world, spawn, before, generated, expires, stage, next, edits, issued, previous, stock,
        restoring);
  }

  private static String coords(Point p) {
    return p.x() + "|" + p.y() + "|" + p.z();
  }

  YamlConfiguration yaml() {
    var yaml = new YamlConfiguration();
    yaml.set("format", 1);
    yaml.set("world", world.toString());
    yaml.set("x", spawn.x());
    yaml.set("y", spawn.y());
    yaml.set("z", spawn.z());
    yaml.set("expires", expires);
    yaml.set("growth-stage", growthStage);
    yaml.set("next-growth", nextGrowth);
    yaml.set("issued", issued);
    yaml.set("restoring-since", restoringSince);
    yaml.set("player-edits", playerEdits.stream().map(StructureRecord::coords).toList());
    yaml.set(
        "blocks",
        before.entrySet().stream()
            .map(e -> coords(e.getKey()) + "|" + e.getValue() + "|" + generated.get(e.getKey()))
            .toList());
    List<String> transitions = new ArrayList<>(), contents = new ArrayList<>();
    previous.forEach(
        (p, states) -> states.forEach(state -> transitions.add(coords(p) + "|" + state)));
    stock.forEach(
        (p, slots) ->
            slots.forEach(
                (slot, item) ->
                    contents.add(coords(p) + "|" + slot + "|" + item.type() + "|" + item.count())));
    yaml.set("previous", transitions);
    yaml.set("stock", contents);
    return yaml;
  }

  void write(Path file) throws IOException {
    GuildData.saveYaml(yaml(), file);
  }
}
