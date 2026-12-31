package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.StructureRotation;

/**
 * Sparse construction drawings shared by the preview, placement and one-time retrofit. An omitted
 * cell is never an instruction to dig. Coordinates use the old door and floor.
 */
final class HallExpansion {
  private static final Map<HallLayout, HallExpansion> DRAWINGS = new EnumMap<>(HallLayout.class);
  final Map<Point, String> cells;
  private final List<Point> flags;

  private HallExpansion(Map<Point, String> cells) {
    this.cells = Collections.unmodifiableMap(cells);
    flags =
        cells.entrySet().stream()
            .filter(e -> e.getValue().contains("_wall_banner"))
            .map(Map.Entry::getKey)
            .toList();
  }

  static synchronized HallExpansion of(HallLayout layout) {
    return DRAWINGS.computeIfAbsent(layout, HallExpansion::read);
  }

  private static HallExpansion read(HallLayout layout) {
    if (layout.structureVersion() == 1) return new HallExpansion(Map.of());
    var extent = layout.extent();
    var palette = new HashMap<String, String>();
    var cells = new LinkedHashMap<Point, String>();
    String resource = "/halls/" + layout.id + ".plan";
    var stream = HallExpansion.class.getResourceAsStream(resource);
    if (stream == null) throw new IllegalStateException("Missing hall drawing " + resource);
    try (var input = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
      Integer height = null;
      for (String line; (line = input.readLine()) != null; ) {
        if (line.isBlank() || line.startsWith("#")) continue;
        String[] row = line.trim().split(" +");
        if (row[0].equals("@") && row.length == 2) {
          height = Integer.parseInt(row[1]);
        } else if (height == null) {
          if (row.length != 2
              || row[0].length() != 2
              || row[0].equals("..")
              || palette.putIfAbsent(row[0], row[1]) != null)
            throw new IllegalArgumentException("Invalid palette in " + resource);
        } else {
          if (row.length != extent.right() - extent.left() + 2)
            throw new IllegalArgumentException("Invalid row width in " + resource);
          int inward = Integer.parseInt(row[0]);
          for (int col = 1; col < row.length; col++) {
            if (row[col].equals("..")) continue;
            Point p = new Point(extent.left() + col - 1, height, inward);
            String state = palette.get(row[col]);
            if (state == null || !extent.contains(p) || cells.putIfAbsent(p, state) != null)
              throw new IllegalArgumentException("Invalid cell at " + p + " in " + resource);
          }
        }
      }
      if (cells.isEmpty()) throw new IllegalArgumentException("Empty drawing " + resource);
      return new HallExpansion(cells);
    } catch (IOException ex) {
      throw new UncheckedIOException("Cannot read " + resource, ex);
    }
  }

  Map<Point, BlockData> edits(Hall hall) {
    var rotation =
        switch (hall.facing()) {
          case SOUTH -> StructureRotation.NONE;
          case WEST -> StructureRotation.CLOCKWISE_90;
          case NORTH -> StructureRotation.CLOCKWISE_180;
          case EAST -> StructureRotation.COUNTERCLOCKWISE_90;
        };
    var shapes = new HashMap<String, BlockData>();
    var edits = new LinkedHashMap<Point, BlockData>();
    cells.forEach(
        (p, spec) ->
            edits.put(
                hall.at(p),
                shapes.computeIfAbsent(
                    spec,
                    key -> {
                      var shape = Bukkit.createBlockData("minecraft:" + key);
                      if (rotation != StructureRotation.NONE) shape.rotate(rotation);
                      return shape;
                    })));
    return edits;
  }

  // A legacy fixture may now hang from a different material. Its backing still has to
  // match the drawing exactly before the one-time decoration repair is allowed.
  org.bukkit.Material support(HallFixture fixture) {
    Point p = fixture.position();
    var face = fixture.supportFace();
    var backing = new Point(p.x() + face.getModX(), p.y() + face.getModY(), p.z() - face.getModZ());
    String spec = cells.get(backing);
    return spec == null
        ? fixture.support()
        : Bukkit.createBlockData("minecraft:" + spec).getMaterial();
  }

  List<Point> flags(Hall hall) {
    return flags.stream().map(hall::at).toList();
  }

  static void labels(Map<Point, List<String>> labels, Hall hall) {
    if (hall.layout() == HallLayout.RED_MESA && !hall.needsExpansion()) {
      labels.put(hall.at(new Point(-3, 2, 7)), List.of("", "Cistern", "Downstairs"));
      labels.put(hall.at(new Point(3, 2, 7)), List.of("", "Sun terrace", "Upstairs"));
      labels.put(hall.at(new Point(-8, 8, 14)), List.of("", "Sunset suite"));
      labels.put(hall.at(new Point(8, 8, 14)), List.of("", "Dawn suite"));
    }
  }
}
