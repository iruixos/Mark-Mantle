package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.GuildData.Rank;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

enum HallLayout {
  STONEWATCH(
      "stonewatch",
      "frontier",
      HallStyle.STONEWATCH,
      11,
      18,
      0,
      13,
      new Point(0, 4, 0),
      new Point(0, 3, 16),
      new Point(0, 1, 16),
      new Point(6, 1, 4),
      List.of(
          new Point(8, 1, 7),
          new Point(8, 1, 13),
          new Point(-8, 6, 13),
          new Point(8, 6, 3),
          new Point(0, 11, 15))),
  RED_MESA(
      "red-mesa",
      "badlands",
      HallStyle.RED_MESA,
      14,
      24,
      0,
      8,
      new Point(0, 4, 2),
      new Point(0, 3, 13),
      new Point(0, 1, 10),
      new Point(-12, 1, 16),
      List.of(
          new Point(-11, 1, 5),
          new Point(-11, 1, 8),
          new Point(-11, 1, 11),
          new Point(11, 1, 6),
          new Point(11, 1, 10))),
  FROSTLINE(
      "frostline",
      "frost",
      HallStyle.FROSTLINE,
      8,
      15,
      -12,
      21,
      new Point(0, 3, 1),
      new Point(0, 3, 8),
      new Point(0, 1, 7),
      new Point(4, -11, 7),
      List.of(
          new Point(-5, 1, 6),
          new Point(5, 7, 8),
          new Point(-5, 7, 6),
          new Point(5, 13, 8),
          new Point(0, 13, 4))),
  TIDEGLASS(
      "tideglass",
      "coast",
      HallStyle.TIDEGLASS,
      10,
      20,
      0,
      14,
      new Point(0, 4, 3),
      new Point(0, 3, 11),
      new Point(0, 1, 10),
      new Point(-5, 7, 15),
      List.of(
          new Point(-8, 1, 7),
          new Point(-8, 1, 12),
          new Point(8, 1, 7),
          new Point(-4, 7, 7),
          new Point(4, 7, 7))),
  SUNSPIRE(
      "sunspire",
      "savannah",
      HallStyle.SUNSPIRE,
      13,
      22,
      0,
      10,
      new Point(0, 4, 0),
      new Point(0, 3, 20),
      new Point(0, 1, 20),
      new Point(3, 1, 6),
      List.of(
          new Point(-10, 1, 7),
          new Point(-10, 1, 11),
          new Point(-10, 1, 16),
          new Point(10, 1, 8),
          new Point(10, 1, 16))),
  WILLOWMERE(
      "willowmere",
      "mangrove-swamp",
      HallStyle.WILLOWMERE,
      11,
      24,
      0,
      14,
      new Point(0, 4, 0),
      new Point(-3, 3, 4),
      new Point(-3, 1, 4),
      new Point(3, 1, 4),
      List.of(
          new Point(-8, 1, 8),
          new Point(8, 1, 8),
          new Point(8, 1, 12),
          new Point(8, 6, 19),
          new Point(-8, 6, 19)));

  final String id;
  final String defaultProfile;
  final HallStyle style;
  final int halfWidth;
  final int back;
  final int bottom;
  final int top;
  final Point entranceSign;
  final Point receptionSign;
  final Point receptionist;
  final Point trader;
  private final List<Point> lecterns;

  HallLayout(
      String id,
      String defaultProfile,
      HallStyle style,
      int halfWidth,
      int back,
      int bottom,
      int top,
      Point entranceSign,
      Point receptionSign,
      Point receptionist,
      Point trader,
      List<Point> lecterns) {
    this.id = id;
    this.defaultProfile = defaultProfile;
    this.style = style;
    this.halfWidth = halfWidth;
    this.back = back;
    this.bottom = bottom;
    this.top = top;
    this.entranceSign = entranceSign;
    this.receptionSign = receptionSign;
    this.receptionist = receptionist;
    this.trader = trader;
    this.lecterns = lecterns;
  }

  int boardVersion() {
    return this == STONEWATCH || this == WILLOWMERE || this == FROSTLINE ? 2 : 1;
  }

  Point lectern(Rank rank) {
    return lecterns.get(rank.ordinal());
  }

  boolean landing(int across, int in) {
    return in == 0 && Math.abs(across) <= (this == RED_MESA ? 3 : 2);
  }

  boolean traderArea(int across, int in) {
    if (across == 0 || in > back - 2 || !foundation(across, in)) return false;
    return switch (this) {
      case RED_MESA -> across >= -12 && across <= -3 && in >= 15 && in <= 18; // Meeting Room
      case FROSTLINE -> across >= 3 && across <= 6 && in >= 7 && in <= 9; // Private Room II
      case TIDEGLASS -> across <= -3 && in >= 13 && in <= 18; // Port side of the upper deck
      case SUNSPIRE -> Math.abs(across - 3) + Math.abs(in - 5) <= 3; // Entrance planter
      default -> true;
    };
  }

  boolean foundation(int across, int in) {
    return switch (this) {
      case STONEWATCH -> Math.abs(across) <= 10 && in >= 1 && in <= 17;
      case RED_MESA ->
          (in >= 3 && in <= 23 && Math.abs(across) <= 13)
              || (in >= 1 && in <= 2 && Math.abs(across) <= 6);
      case FROSTLINE ->
          FrostlineHall.inside(across, in)
              || in == 1 && Math.abs(across) <= 2
              || Math.abs(across) == 8 && (in == 5 || in == 12);
      case TIDEGLASS -> TideglassHall.foundation(across, in);
      case SUNSPIRE -> SunspireHall.foundation(across, in);
      case WILLOWMERE -> WillowmereHall.foundation(across, in);
    };
  }

  // The original dry survey and its door anchor stay fixed, even for a waterfront extension.
  // Extents include overhangs, exposed piers, basement liner and the highest roof ornaments.
  record Extent(int left, int right, int front, int rear, int low, int high) {
    boolean contains(Point p) {
      return p.x() >= left
          && p.x() <= right
          && p.z() >= front
          && p.z() <= rear
          && p.y() >= low
          && p.y() <= high;
    }

    String dimensions() {
      return "%d × %d × %d".formatted(right - left + 1, rear - front + 1, high - low + 1);
    }
  }

  int structureVersion() {
    return switch (this) {
      case STONEWATCH, TIDEGLASS -> 3;
      case RED_MESA -> 2;
      default -> 1;
    };
  }

  Extent original() {
    return new Extent(-halfWidth, halfWidth, 0, back, bottom, top);
  }

  Extent extent() {
    return switch (this) {
      case STONEWATCH -> new Extent(-12, 12, -5, 19, -1, 19);
      case TIDEGLASS -> new Extent(-19, 17, -1, 28, -4, 28);
      case RED_MESA -> new Extent(-14, 14, -1, 24, -6, 17);
      default -> original();
    };
  }

  String dimensions() {
    return extent().dimensions();
  }

  static HallLayout forHallId(String id) {
    return named(id).orElse(STONEWATCH);
  }

  private static Optional<HallLayout> named(String id) {
    String canonical =
        switch (id) {
          case "red-mesa-lodge" -> RED_MESA.id;
          case "frostline-hall" -> FROSTLINE.id;
          default -> id;
        };
    return Arrays.stream(values()).filter(layout -> layout.id.equals(canonical)).findFirst();
  }

  static HallLayout parse(String value) {
    return named(value.toLowerCase(Locale.ROOT))
        .orElseThrow(() -> new IllegalArgumentException("Unknown hall layout " + value + "."));
  }

  static List<String> ids() {
    return Arrays.stream(values()).map(layout -> layout.id).toList();
  }
}
